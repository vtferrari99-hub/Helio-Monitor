package com.coffeelabs.monitor.guard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.net.VpnService
import android.os.Build
import android.util.Base64
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import com.coffeelabs.monitor.MonitorApp
import com.coffeelabs.monitor.R
import com.coffeelabs.monitor.data.FwAlert
import com.coffeelabs.monitor.data.FwHit
import com.coffeelabs.monitor.data.FwLogic
import com.coffeelabs.monitor.data.KeystoreSealer
import com.coffeelabs.monitor.data.TrustLogic
import java.io.FileInputStream
import java.net.InetAddress
import java.net.InetSocketAddress

/**
 * Firewall do celular, sem root: o Hélio se registra como a VPN do aparelho, mas uma VPN que não vai a lugar nenhum.
 * - Apps bloqueados: a internet deles entra neste portão e é descartada aqui. Nada é enviado para fora.
 * - Apps liberados: nem passam por aqui (seguem direto, sem perder velocidade e sem o Hélio ver nada deles).
 * - Bloqueio geral (trava de pânico): todos os apps entram no portão. Ligações e SMS continuam.
 * - Prontidão (ligado, mas sem app bloqueado): a VPN fica de pé sem receber tráfego, para o bloqueio geral valer na hora.
 * - Só em primeiro plano: o app tem internet enquanto está na tela. Saiu (ou a tela apagou), começa o relógio de 10 s
 *   dele; venceu, ele entra no portão. Voltou, sai do portão na hora. Quem está na tela vem dos dados de uso do Android
 *   (o Hélio Toque só enxerga Configurações e Deco, por segurança). Sem acesso ao uso, o app fica no portão o tempo todo.
 * O Hélio lê só o cabeçalho de cada pacote barrado (para onde ia), nunca o conteúdo, e guarda só o registro das tentativas.
 * - Rede confiável (1.68.0): os apps que você escolher só têm internet no Wi-Fi que você marcou como confiável ou nos
 *   dados móveis. Em outro Wi-Fi (hotel, shopping, clone do de casa) entram no portão. Liberar por 30 min pede a digital.
 * Limites: o Android aceita uma VPN por vez, e Bluetooth, NFC e USB não passam por aqui.
 */
class HelioFirewall : VpnService() {

    companion object {
        private const val ACTION_STOP = "com.coffeelabs.monitor.FW_STOP"
        private const val CHANNEL = "helio_fw"
        private const val NOTE_ID = 7741

        private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_fw", Context.MODE_PRIVATE)

        /** Você pediu o firewall ligado? (pode estar ligado e o Android ter derrubado: veja [running]) */
        fun on(ctx: Context) = prefs(ctx).getBoolean("on", false)

        /** Bloqueio geral valendo agora (nenhum app usa a internet)? */
        fun total(ctx: Context) = prefs(ctx).getBoolean("total", false)

        fun blocked(ctx: Context): Set<String> = prefs(ctx).getStringSet("blocked", emptySet()).orEmpty()

        /** Apps "só em primeiro plano": internet só enquanto estão na tela. */
        fun bgOnly(ctx: Context): Set<String> = prefs(ctx).getStringSet("bg_only", emptySet()).orEmpty()

        /** App na tela agora, pelos dados de uso (null = tela apagada ou ainda não sei). */
        @Volatile var onScreen: String? = null
            private set

        /** Hora em que cada app "só em primeiro plano" saiu da tela (o relógio de 10 s dele). */
        private val leftAt = java.util.concurrent.ConcurrentHashMap<String, Long>()

        /** Apps no portão neste momento (o último portão montado). */
        @Volatile var gated: Set<String> = emptySet()
            private set

        @Volatile private var instance: HelioFirewall? = null

        /** Quem deve estar no portão agora. */
        fun gateNow(ctx: Context, now: Long = System.currentTimeMillis()): Set<String> =
            FwLogic.gate(blocked(ctx), bgOnly(ctx), onScreen, HashMap(leftAt), now) + trustCut(ctx, now)

        // ---------- rede confiável (1.68.0) ----------
        /** Apps "só em rede confiável": internet só no Wi-Fi confiável ou nos dados móveis. */
        fun trustedOnly(ctx: Context): Set<String> = prefs(ctx).getStringSet("trusted_only", emptySet()).orEmpty()

        /** Põe (corta na hora, sem digital) ou tira o app da lista. Pôr deixa o firewall pedido como ligado. */
        fun setTrustedOnly(ctx: Context, pkg: String, on: Boolean): Boolean {
            val set = trustedOnly(ctx)
            val e = prefs(ctx).edit().putStringSet("trusted_only", if (on) set + pkg else set - pkg)
            if (on) e.putBoolean("on", true)
            e.commit()
            return apply(ctx)
        }

        /** Os Wi-Fi que você marcou como confiáveis. */
        fun spots(ctx: Context): List<TrustLogic.Spot> = TrustLogic.decode(prefs(ctx).getString("trust_spots", "").orEmpty())

        private fun saveSpots(ctx: Context, list: List<TrustLogic.Spot>) {
            prefs(ctx).edit().putString("trust_spots", TrustLogic.encode(list)).commit()
            trust = null // julga de novo com a lista nova
        }

        /** Marca a rede de agora (com a digital, pelo chat). null = não deu para ler o nome ou o ponto de acesso. */
        fun markTrusted(ctx: Context, now: TrustLogic.Now): TrustLogic.Spot? {
            val next = TrustLogic.mark(spots(ctx), now) ?: return null
            saveSpots(ctx, next)
            netNow = now
            apply(ctx)
            return next.firstOrNull { it.ssid == TrustLogic.cleanSsid(now.ssid) }
        }

        /** Esquecer um Wi-Fi confiável só aperta a proteção: não pede a digital. */
        fun forgetTrusted(ctx: Context, ssid: String): Boolean {
            val list = spots(ctx)
            if (list.none { it.ssid == ssid }) return false
            saveSpots(ctx, TrustLogic.forget(list, ssid))
            apply(ctx)
            return true
        }

        fun releaseUntil(ctx: Context): Long = prefs(ctx).getLong("trust_release", 0L)

        /** Libera os protegidos por 30 min fora da rede confiável (com a digital, pelo chat). */
        fun releaseTrusted(ctx: Context): Boolean {
            prefs(ctx).edit().putLong("trust_release", System.currentTimeMillis() + TrustLogic.RELEASE_MS).commit()
            return apply(ctx)
        }

        /** A rede de agora, como o vigia do portão leu por último (sem o vigia, uma leitura rápida). */
        @Volatile var netNow: TrustLogic.Now? = null
            private set
        @Volatile private var trust: TrustLogic.Verdict? = null
        /** DNS privado da rede de agora, na última leitura do vigia (null = ainda não li). */
        @Volatile var dnsNow: TrustLogic.Dns? = null
            private set

        fun verdict(ctx: Context): TrustLogic.Verdict =
            trust ?: TrustLogic.judge(netNow ?: quickNet(ctx), spots(ctx)).also { trust = it }

        /** Protegidos que ficam sem internet agora por causa da rede. */
        fun trustCut(ctx: Context, now: Long = System.currentTimeMillis()): Set<String> {
            val list = trustedOnly(ctx)
            if (list.isEmpty()) return emptySet()
            return TrustLogic.cut(list, verdict(ctx).level, releaseUntil(ctx), now)
        }

        /** Tudo que a conversa mostra sobre a rede confiável. */
        fun trustView(ctx: Context): TrustLogic.View {
            val now = System.currentTimeMillis()
            // sem o portão de pé ninguém vigia a rede: a leitura guardada pode ser velha
            val n = (if (running) netNow else null) ?: quickNet(ctx)
            val v = if (running) verdict(ctx) else TrustLogic.judge(n, spots(ctx))
            val dns = (if (running) dnsNow else null) ?: runCatching {
                val cm = ctx.getSystemService(ConnectivityManager::class.java)
                @Suppress("DEPRECATION")
                val net = cm.allNetworks.firstOrNull { cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) == true && cm.getNetworkCapabilities(it)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true }
                net?.let { cm.getLinkProperties(it) }?.let { TrustLogic.dns(it.isPrivateDnsActive, it.privateDnsServerName) }
            }.getOrNull()
            return TrustLogic.View(
                n, v, spots(ctx), (releaseUntil(ctx) - now).coerceAtLeast(0L), dns,
                cutting = running && TrustLogic.cut(trustedOnly(ctx), v.level, releaseUntil(ctx), now).isNotEmpty(), watching = running,
            )
        }

        /**
         * Leitura rápida da rede (sem esperar o Android), para quando o vigia do portão ainda não leu: o tipo pela lista de
         * redes e o nome do Wi-Fi pelo jeito antigo (só vem com a localização liberada). Na dúvida, o Wi-Fi fica não confiável.
         */
        @Suppress("DEPRECATION")
        internal fun quickNet(ctx: Context): TrustLogic.Now = runCatching {
            val cm = ctx.getSystemService(ConnectivityManager::class.java)
            val list = cm.allNetworks.mapNotNull { n -> cm.getNetworkCapabilities(n)?.let { kindOf(it) } }
            val kind = TrustLogic.pick(list)
            if (kind != TrustLogic.Kind.WIFI) return@runCatching TrustLogic.Now(kind)
            val info = ctx.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo
            wifiNow(info)
        }.getOrDefault(TrustLogic.Now(TrustLogic.Kind.NONE))

        /** Tipo da rede (Wi-Fi, dados ou outra) e se a internet dela está confirmada. VPN não conta. */
        internal fun kindOf(c: NetworkCapabilities): Pair<TrustLogic.Kind, Boolean>? {
            if (!c.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)) return null
            val ok = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
            return when {
                c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> TrustLogic.Kind.WIFI to ok
                c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> TrustLogic.Kind.CELL to ok
                else -> null
            }
        }

        internal fun wifiNow(info: WifiInfo?): TrustLogic.Now = TrustLogic.Now(
            TrustLogic.Kind.WIFI,
            TrustLogic.cleanSsid(info?.ssid),
            TrustLogic.cleanBssid(info?.bssid),
            if (Build.VERSION.SDK_INT >= 31 && info != null) com.coffeelabs.monitor.data.WifiCheck.strength(info.currentSecurityType) else -1,
        )

        /** Apps que saíram da tela e ainda estão na folga: pacote → ms até cortar. */
        fun countdown(ctx: Context): Map<String, Long> = FwLogic.countdown(bgOnly(ctx), onScreen, HashMap(leftAt), System.currentTimeMillis())

        /**
         * Liga/desliga o "só em primeiro plano" de um app. Ligar tira o app do bloqueio total (fica só fora da tela) e já
         * começa o relógio dele (ele não está na tela: você está no Hélio). Desligar devolve a internet na hora.
         */
        fun setBgOnly(ctx: Context, pkg: String, on: Boolean): Boolean {
            val set = bgOnly(ctx)
            val e = prefs(ctx).edit().putStringSet("bg_only", if (on) set + pkg else set - pkg)
            if (on) {
                // 1.72.0: fica fixo no pop-up do escudo
                e.putStringSet("pinned", pinned(ctx) + pkg)
                e.putStringSet("blocked", blocked(ctx) - pkg).putBoolean("on", true)
                if (onScreen != pkg) leftAt[pkg] = System.currentTimeMillis()
            } else leftAt.remove(pkg)
            e.commit()
            return apply(ctx)
        }

        /** O portão está de pé neste momento? */
        @Volatile var running = false
            private set

        /**
         * 1.50.0: o portão está em prontidão (ligado, mas sem app barrado agora)? Nesse estado só o próprio Hélio fica
         * "dentro" da VPN, sem rota, e o Android passava a tratar a VPN vazia como a internet do Hélio: os nomes não
         * resolviam ("Unable to resolve host"). Agora a VPN de prontidão deixa o Hélio sair pela rede de verdade
         * (o portão de internet do Hélio escolhe essa rede quando isto está ligado).
         */
        @Volatile var standby = false
        /** 1.64.0: quantos apps sem internet o aviso fixo mostrou por último (a barra do Hélio mostra o mesmo número). */
        @Volatile var shownFull = -1
            private set

        /** Último problema ao montar o portão (para o Hélio contar na conversa). */
        @Volatile var lastError: String? = null
            private set

        /** O Android já tem o seu "sim" para o Hélio ser a VPN? (sem isso nada liga) */
        fun ready(ctx: Context): Boolean = runCatching { prepare(ctx) == null }.getOrDefault(false)

        /** Tela do Android que pede o "sim" (null = já foi dado). */
        fun consentIntent(ctx: Context): Intent? = runCatching { prepare(ctx) }.getOrNull()

        fun turnOn(ctx: Context): Boolean {
            prefs(ctx).edit().putBoolean("on", true).apply()
            return apply(ctx)
        }

        /** Desliga tudo: firewall e bloqueio geral. Os apps bloqueados continuam na lista para a próxima vez. */
        fun turnOff(ctx: Context) {
            prefs(ctx).edit().putBoolean("on", false).putBoolean("total", false).apply()
            apply(ctx)
        }

        /**
         * 1.72.0: apps que já foram bloqueados ficam fixos no pop-up do escudo (com On e Off), mesmo depois de liberados.
         * Os bloqueados de antes desta versão entram na primeira leitura.
         */
        fun pinned(ctx: Context): Set<String> = prefs(ctx).getStringSet("pinned", emptySet()).orEmpty() + blocked(ctx)

        /** Tira um app da lista fixa (só se ele não estiver bloqueado). */
        fun unpin(ctx: Context, pkg: String) {
            if (pkg in blocked(ctx)) return
            prefs(ctx).edit().putStringSet("pinned", prefs(ctx).getStringSet("pinned", emptySet()).orEmpty() - pkg).apply()
        }

        fun setBlocked(ctx: Context, pkg: String, block: Boolean): Boolean {
            val set = blocked(ctx)
            // 1.72.0: quem passou pelo firewall fica fixo no pop-up do escudo
            prefs(ctx).edit().putStringSet("pinned", pinned(ctx) + pkg).commit()
            // bloquear de vez vale mais que o "só em primeiro plano"; liberar devolve a internet o tempo todo
            val changed = (pkg in set) != block
            val ed = prefs(ctx).edit().putStringSet("blocked", if (block) set + pkg else set - pkg).putStringSet("bg_only", bgOnly(ctx) - pkg)
            // 1.98.0: conta cada vez que você bloqueia ou libera um app (o top 10 do pop-up; a tela não mostra número)
            if (changed) ed.putString("moves", com.coffeelabs.monitor.data.FwMoves.bump(moves(ctx), pkg))
            ed.commit()
            leftAt.remove(pkg)
            return apply(ctx)
        }

        /** Quantas vezes cada app foi bloqueado ou liberado pelo Hélio (ver [com.coffeelabs.monitor.data.FwMoves]). */
        fun moves(ctx: Context): String? = prefs(ctx).getString("moves", null)

        /** Bloqueio geral: todos os apps sem internet, na hora. Só corta; devolve false se o Android ainda não deu o "sim" da VPN. */
        fun cutAll(ctx: Context): Boolean {
            if (!ready(ctx)) return false
            prefs(ctx).edit().putBoolean("total", true).apply()
            return apply(ctx)
        }

        fun release(ctx: Context) {
            prefs(ctx).edit().putBoolean("total", false).apply()
            apply(ctx)
        }

        /** Deixa o portão do jeito que as escolhas pedem: sobe, refaz ou derruba. Devolve true se ele deve estar de pé. */
        fun apply(ctx: Context): Boolean {
            val app = ctx.applicationContext
            val wanted = total(app) || on(app)
            if (!wanted || !ready(app)) {
                if (running) runCatching { app.startService(Intent(app, HelioFirewall::class.java).setAction(ACTION_STOP)) }
                return false
            }
            // portão já de pé: refaz na hora, no próprio serviço (desbloqueio depois da digital não espera nada)
            instance?.let { svc -> svc.main.postAtFrontOfQueue { svc.configure() }; return true }
            val i = Intent(app, HelioFirewall::class.java)
            // com o Hélio aberto basta o início comum; fechado (trava pelo bloco rápido), o Android exige o início "em primeiro plano"
            return runCatching { app.startService(i); true }
                .recoverCatching { app.startForegroundService(i); true }
                .getOrElse { lastError = it.message ?: "o Android não deixou iniciar agora"; false }
        }

        /**
         * 0.91.0: o celular reiniciou ou o Hélio foi atualizado, e o Android derrubou o portão junto.
         * Se você tinha deixado o firewall (ou o bloqueio geral) ligado, ele sobe de novo sozinho, sem esperar você abrir o Hélio.
         * Se não der para subir, você recebe um aviso na hora (antes, os apps bloqueados voltavam a ter internet calados).
         */
        fun restore(ctx: Context, why: String) {
            val app = ctx.applicationContext
            if (!(total(app) || on(app)) || running) return
            val ok = ready(app) && apply(app)
            if (ok) { note(app, "Firewall religado sozinho depois de $why."); return }
            val reason = if (!ready(app)) "o Android retirou o \"sim\" da VPN do Hélio" else (lastError ?: "o Android não deixou iniciar agora")
            val text = "Depois de $why, o firewall não voltou ($reason). Os apps bloqueados podem estar com internet. Abra o Hélio ou peça \"ligar firewall\"."
            note(app, "⚠️ $text")
            alert(
                app, FwAlert.Kind.PORTAO_CAIU, "fw:estado", "⚠️ Firewall não voltou", text,
                HelioPopup.Tone.WARN, listOf(HelioPopup.Btn.Ask("Abrir chat Firewall", ASK_OPEN), HelioPopup.Btn.VpnSettings("VPN sempre ativa")),
            )
        }

        /**
         * 1.86.0: aviso do firewall fora do chat. O dono pediu os avisos do firewall só no chat Firewall e a barra só para
         * risco de invasão ([FwAlert.bar]): esse vira alerta na barra, no canal de alertas de segurança, mesmo com o Hélio aberto.
         * O resto (app barrado, segundo plano, Wi-Fi fora da lista…) fica só no chat Firewall e no Storage: sem barra e sem
         * o cartão de notificações do Hélio. Quem chama já mandou o texto para o chat ([noteRoom]).
         */
        fun alert(
            ctx: Context, kind: FwAlert.Kind, key: String, title: String, text: String,
            tone: HelioPopup.Tone, buttons: List<HelioPopup.Btn> = listOf(HelioPopup.Btn.Ask("Abrir chat Firewall", ASK_OPEN)),
        ) {
            if (FwAlert.bar(kind)) {
                HelioPopup.show(ctx, key, title, text, tone, buttons, force = true, channel = MonitorApp.CHANNEL_ALERTS)
                return
            }
            // o Storage continua guardando (os "registros do firewall" e os cruzamentos dependem dele)
            val level = when (tone) { HelioPopup.Tone.BAD -> 2; HelioPopup.Tone.WARN -> 1; else -> 0 }
            runCatching { com.coffeelabs.monitor.store.HelioStore.recordNotice(key, level, title, text) }
            // aviso de rotina de uma versão antiga, ainda parado na barra: sai
            HelioPopup.cancel(ctx, key)
        }

        // ---------- avisos para o chat Firewall (ficam guardados até você abrir o chat) ----------
        /** Pergunta fixa que o aviso usa para abrir o Hélio direto no chat Firewall. */
        const val ASK_OPEN = "abrir chat firewall"
        private const val MAX_NOTES = 60
        private val noteLock = Any()

        /** O chat Firewall está aberto? Então ele é avisado na hora de que há aviso novo. */
        @Volatile var listener: (() -> Unit)? = null

        private fun note(ctx: Context, text: String) {
            val hm = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale("pt", "BR")).format(java.util.Date())
            synchronized(noteLock) {
                val all = prefs(ctx).getString("notes", "").orEmpty().lines().filter { it.isNotBlank() } + "$hm · ${text.replace('\n', ' ')}"
                prefs(ctx).edit().putString("notes", all.takeLast(MAX_NOTES).joinToString("\n")).apply()
            }
            runCatching { listener?.invoke() }
        }

        /** Aviso de outra vigia (ex.: internet em segundo plano) que também cai no chat Firewall. */
        fun noteRoom(ctx: Context, text: String) = note(ctx, text)

        /** Avisos ainda não mostrados no chat, do mais antigo para o mais novo. Quem pega, leva (não repete). */
        fun takeNotes(ctx: Context): List<String> = synchronized(noteLock) {
            val all = prefs(ctx).getString("notes", "").orEmpty().lines().filter { it.isNotBlank() }
            if (all.isNotEmpty()) prefs(ctx).edit().remove("notes").apply()
            all
        }

        fun pendingNotes(ctx: Context): Int = synchronized(noteLock) { prefs(ctx).getString("notes", "").orEmpty().lines().count { it.isNotBlank() } }

        // ---------- registro das tentativas barradas ----------
        // 1.67.0: o registro (hora, app, site e porta) fica trancado com uma chave do chip de segurança, como as
        // conversas. Antes ficava aberto nas preferências do app. Se o chip não responder, nada é gravado aberto.
        private val logLock = Any()
        private var mem: List<FwHit>? = null
        private val logSealer by lazy { KeystoreSealer("helio_firewall") }
        private val LOG_AAD = "helio_fw_log".toByteArray()

        fun log(ctx: Context): List<FwHit> = synchronized(logLock) {
            mem ?: readLog(ctx).lines().mapNotNull { FwLogic.decode(it) }.also { mem = it }
        }

        /** Lê o registro trancado. O de versão antiga, ainda aberto, é trancado na hora e o aberto apagado. */
        private fun readLog(ctx: Context): String {
            val p = prefs(ctx)
            p.getString("log.c", null)?.let { enc ->
                return runCatching {
                    String(logSealer.open(Base64.decode(enc, Base64.NO_WRAP), LOG_AAD), Charsets.UTF_8)
                }.getOrDefault("")
            }
            val plain = p.getString("log", null) ?: return ""
            sealLog(ctx, plain)
            return plain
        }

        /** Grava trancado e apaga o aberto. Se o chip não responder, o aberto some e nada novo é gravado. */
        private fun sealLog(ctx: Context, text: String) {
            val enc = runCatching {
                Base64.encodeToString(logSealer.seal(text.toByteArray(Charsets.UTF_8), LOG_AAD), Base64.NO_WRAP)
            }.getOrNull()
            val e = prefs(ctx).edit().remove("log")
            if (enc != null) e.putString("log.c", enc) else e.remove("log.c")
            e.apply()
        }

        fun clearLog(ctx: Context) = synchronized(logLock) {
            mem = emptyList()
            prefs(ctx).edit().remove("log").remove("log.c").apply()
        }

        private fun addHit(ctx: Context, h: FwHit) = synchronized(logLock) { mem = FwLogic.addHit(log(ctx), h) }

        private fun saveLog(ctx: Context) = synchronized(logLock) {
            mem?.let { l -> sealLog(ctx, l.joinToString("\n") { FwLogic.encode(it) }) }
        }
    }

    private var tun: ParcelFileDescriptor? = null

    /** Cada vez que o portão é refeito este número muda, e a leitura antiga se encerra sozinha. */
    @Volatile private var generation = 0
    private val labels = HashMap<String, String>()
    private val owners = HashMap<Long, String>()
    private val lastNotice = HashMap<String, Long>()
    private val sinceNotice = HashMap<String, Int>()
    private var lastSave = 0L
    internal val main = Handler(Looper.getMainLooper())
    /** Dia (desde 1970) do último registro no Storage de cada app "só em primeiro plano": um por dia (o chat recebe todos). */
    private val bgPopupDay = HashMap<String, Long>()
    @Volatile private var watching = false
    @Volatile private var rebuildAsked = false

    override fun onCreate() {
        super.onCreate()
        instance = this
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL, "Firewall do Hélio", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Aviso fixo enquanto o firewall está de pé"
                setShowBadge(false)
            },
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            shutdown()
            return START_NOT_STICKY
        }
        foreground(note("Montando o portão…"))
        configure()
        return START_STICKY
    }

    /** O Android tirou a VPN do Hélio: outra VPN assumiu, ou ela foi desligada nas configurações. Você fica sabendo na hora. */
    override fun onRevoke() {
        val hadRules = total(this) || blocked(this).isNotEmpty()
        shutdown()
        val text = "Outra VPN assumiu ou a VPN do Hélio foi desligada nas configurações." +
            (if (hadRules) " Os apps bloqueados voltaram a ter internet." else "") + " Para religar: peça \"ligar firewall\"."
        note(this, "⚠️ Firewall desligado pelo Android. $text")
        alert(this, FwAlert.Kind.VPN_TOMADA, "fw:estado", "⚠️ Firewall desligado pelo Android", text, HelioPopup.Tone.WARN)
        super.onRevoke()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        unwatchNet()
        watching = false
        generation++
        running = false
        standby = false
        runCatching { tun?.close() }
        tun = null
        saveLog(this)
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance === this) instance = null
        unwatchNet()
        watching = false
        generation++
        running = false
        standby = false
        runCatching { tun?.close() }
        tun = null
        saveLog(this)
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    /** Monta (ou refaz) o portão conforme as escolhas guardadas. Sempre na linha principal. */
    internal fun configure() {
        rebuildAsked = false
        if (!(total(this) || on(this))) { shutdown(); return }
        // portão subindo agora: a leitura de rede guardada pode ser velha; o vigia lê de novo logo em seguida
        if (netCb == null) { trust = null; netNow = null; dnsNow = null }
        val total = total(this)
        val wanted = gateNow(this)
        val b = Builder().setSession("Firewall do Hélio").addAddress("10.111.222.1", 32)
        val v6 = runCatching { b.addAddress("fd00:7a65:7573::1", 128) }.isSuccess
        fun routeAll() {
            b.addRoute("0.0.0.0", 0)
            // sem isto um app bloqueado escaparia pelo IPv6
            if (v6) runCatching { b.addRoute("::", 0) }
        }
        var count = 0
        if (total) {
            // 1.98.0: bloqueio geral corta todos os apps, menos o próprio Hélio (ele segue com a internet dele)
            routeAll()
            runCatching { b.addDisallowedApplication(packageName) }
        } else {
            wanted.forEach { p -> if (runCatching { b.addAllowedApplication(p) }.isSuccess) count++ } // app desinstalado é só pulado
            // prontidão: só o próprio Hélio "dentro" e nenhuma rota, então nenhum tráfego entra.
            // 1.50.0: e o Hélio pode sair pela rede de verdade (sem isto a internet do próprio Hélio caía na VPN vazia).
            // Só aqui: com app barrado, nada de desvio, senão o app barrado escaparia.
            if (count > 0) routeAll() else { runCatching { b.addAllowedApplication(packageName) }; runCatching { b.allowBypass() } }
        }
        val fresh = runCatching { b.establish() }.getOrElse { lastError = it.message; null }
        if (fresh == null) {
            if (lastError == null) lastError = "o Android não entregou a VPN (o \"sim\" foi retirado?)"
            note(this, "⚠️ O firewall não subiu: $lastError. Peça \"ligar firewall\" para tentar de novo.")
            alert(
                this, FwAlert.Kind.PORTAO_CAIU, "fw:estado", "⚠️ O firewall não subiu",
                "Não consegui montar o portão: $lastError. Peça \"ligar firewall\" no chat Firewall.", HelioPopup.Tone.WARN,
            )
            shutdown()
            return
        }
        lastError = null
        val gen = ++generation // a leitura antiga percebe e fecha o portão antigo; o novo já está valendo
        tun = fresh
        gated = if (total) emptySet() else wanted
        standby = !total && count == 0
        running = true
        if (total || count > 0) read(fresh, gen, total)
        // 1.68.0: vigia a rede (Wi-Fi confiável, dados ou Wi-Fi estranho) e o DNS privado enquanto o portão está de pé
        watchNet()
        val leftRelease = releaseUntil(this) - System.currentTimeMillis()
        if (leftRelease > 0 && trustedOnly(this).isNotEmpty()) {
            main.removeCallbacks(releaseEnd)
            main.postDelayed(releaseEnd, leftRelease + 500)
        }
        val bg = bgOnly(this).size
        val full = blocked(this).size
        val cutTrust = if (total) 0 else (trustCut(this) - blocked(this)).size
        shownFull = full
        foreground(
            note(
                when {
                    total -> "Bloqueio geral: todos os apps, menos o Hélio, sem internet. Ligações e SMS continuam."
                    full == 0 && bg == 0 && cutTrust == 0 -> "De prontidão: nenhum app bloqueado."
                    else -> listOfNotNull(
                        full.takeIf { it > 0 }?.let { if (it == 1) "1 app sem internet" else "$it apps sem internet" },
                        bg.takeIf { it > 0 }?.let { if (it == 1) "1 app só com internet na tela" else "$it apps só com internet na tela" },
                        cutTrust.takeIf { it > 0 }?.let { if (it == 1) "1 protegido fora (Wi-Fi não confiável)" else "$it protegidos fora (Wi-Fi não confiável)" },
                    ).joinToString(" · ") + "."
                },
            ),
        )
        if (bg > 0) watch()
    }

    /**
     * Vigia qual app está na tela (dados de uso do Android) enquanto houver app "só em primeiro plano".
     * A cada ~0,7 s com a tela acesa (2 s apagada): troca de app começa ou cancela o relógio de 10 s de cada um,
     * e o portão é refeito só quando quem deve estar nele muda.
     */
    private fun watch() {
        if (watching) return
        watching = true
        Thread({
            val usm = getSystemService(UsageStatsManager::class.java)
            val pm = getSystemService(PowerManager::class.java)
            // olha as últimas horas na primeira vez: quem está na tela pode ter aberto há tempo (sem evento novo)
            var since = System.currentTimeMillis() - 3 * 3600_000L
            val ev = UsageEvents.Event()
            try {
                while (watching && instance === this) {
                    val bg = bgOnly(this)
                    if (bg.isEmpty()) break
                    val now = System.currentTimeMillis()
                    val awake = pm?.isInteractive != false
                    var next = onScreen
                    if (!awake) next = null
                    else if (usm != null) {
                        // só o último app que voltou para a tela interessa; sem evento novo, continua o mesmo
                        runCatching {
                            val events = usm.queryEvents(since, now)
                            while (events.hasNextEvent()) {
                                events.getNextEvent(ev)
                                if (ev.eventType == UsageEvents.Event.ACTIVITY_RESUMED) next = ev.packageName
                            }
                        }
                        since = now
                    }
                    val prev = onScreen
                    if (next != prev) {
                        val m = FwLogic.onSwitch(prev, next, bg, HashMap(leftAt), now)
                        leftAt.keys.retainAll(m.keys)
                        leftAt.putAll(m)
                        onScreen = next
                    }
                    // raio-X de rede: venceu os 30 min, termina (e o app volta como estava)
                    runCatching { XRay.tick(this, now) }
                    if (running && !total(this) && !rebuildAsked && gateNow(this, now) != gated) {
                        rebuildAsked = true
                        main.post { configure() }
                    }
                    Thread.sleep(if (awake) 700 else 2000)
                }
            } catch (_: InterruptedException) {
            } finally {
                watching = false
            }
        }, "helio-firewall-tela").apply { isDaemon = true }.start()
    }

    /** Lê o que os apps bloqueados tentam mandar, anota para onde ia e descarta. Dorme enquanto não chega nada. */
    private fun read(pfd: ParcelFileDescriptor, gen: Int, total: Boolean) {
        Thread({
            val input = FileInputStream(pfd.fileDescriptor)
            val buf = ByteArray(32767)
            val poll = StructPollfd().apply { fd = pfd.fileDescriptor; events = OsConstants.POLLIN.toShort() }
            val bad = OsConstants.POLLERR or OsConstants.POLLHUP or OsConstants.POLLNVAL
            try {
                while (gen == generation) {
                    val ready = Os.poll(arrayOf(poll), 1000)
                    val now = System.currentTimeMillis()
                    if (now - lastSave > 15_000) { lastSave = now; saveLog(this) }
                    if (ready <= 0) continue
                    if ((poll.revents.toInt() and bad) != 0) break
                    val n = input.read(buf)
                    if (n > 0) runCatching { onPacket(buf, n, total, now) }
                }
            } catch (_: Exception) {
                // portão fechado no meio da leitura: é o fim normal
            } finally {
                // cada leitura fecha o próprio portão (o novo, se houver, é outro)
                if (tun !== pfd) runCatching { pfd.close() }
            }
        }, "helio-firewall").apply { isDaemon = true }.start()
    }

    private fun onPacket(buf: ByteArray, n: Int, total: Boolean, now: Long) {
        val p = FwLogic.parse(buf, n) ?: return
        val pkg = owner(p.proto, p.src, p.srcPort, p.dst, p.dstPort, now)
        val label = if (pkg == UNKNOWN) "App bloqueado" else labels.getOrPut(pkg) {
            runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
        }
        val host = FwLogic.target(p)
        addHit(this, FwHit(now, pkg, label, host, p.dstPort))
        if (!total && pkg in bgOnly(this)) {
            // raio-X de rede: só anota (o resultado sai inteiro no fim)
            if (XRay.active(pkg)) { XRay.onHit(this, pkg, host); return }
            onBgHit(pkg, label, host, p.dstPort, now); return
        }
        // protegido fora da rede confiável: o aviso da troca de rede já chegou; aqui só o chat Firewall, com resumo
        if (!total && pkg !in blocked(this) && pkg in trustedOnly(this)) { onTrustHit(pkg, label, host, p.dstPort, now); return }
        // avisos: o primeiro de cada app na hora; depois, um resumo a cada 10 minutos (com quantas tentativas foram)
        val key = if (total) "geral" else pkg
        sinceNotice[key] = (sinceNotice[key] ?: 0) + 1
        if (!FwLogic.due(lastNotice[key], now)) return
        val count = sinceNotice.remove(key) ?: 1
        lastNotice[key] = now
        val port = FwLogic.portName(p.dstPort).let { if (it.isEmpty()) "" else " ($it)" }
        val many = if (count > 1) " $count tentativas desde o último aviso." else ""
        // 1.86.0: app barrado é o firewall fazendo o trabalho dele: só o chat Firewall (e o Storage), sem barra
        note(this, "🧱 " + (if (total) "Bloqueio geral: barrei $label" else "Barrei $label") + ", que tentou acessar $host$port.$many")
        if (total) alert(
            this, FwAlert.Kind.BLOQUEIO_GERAL, "fw:geral", "🧱 Bloqueio geral: barrei $label",
            "Tentou acessar $host$port.$many Nenhum app usa a internet até você encerrar o bloqueio geral no Hélio.", HelioPopup.Tone.INFO,
        ) else alert(this, FwAlert.Kind.BARROU_APP, "fw:$pkg", "🧱 Firewall barrou $label", "Tentou acessar $host$port.$many", HelioPopup.Tone.INFO)
    }

    /**
     * App "só em primeiro plano" tentou usar a internet fora da tela: o chat Firewall recebe o aviso (o primeiro na hora,
     * depois um resumo a cada 10 min). 1.86.0: não vai mais para a barra (antes ia uma vez por dia por app).
     */
    private fun onBgHit(pkg: String, label: String, host: String, port: Int, now: Long) {
        val key = "bg:$pkg"
        sinceNotice[key] = (sinceNotice[key] ?: 0) + 1
        if (!FwLogic.due(lastNotice[key], now)) return
        val count = sinceNotice.remove(key) ?: 1
        lastNotice[key] = now
        val where = FwLogic.portName(port).let { if (it.isEmpty()) "" else " ($it)" }
        val many = if (count > 1) " $count tentativas desde o último aviso." else ""
        note(this, "🌙 $label tentou usar a internet em segundo plano ($host$where) e eu barrei.$many")
        val day = now / 86_400_000L
        if (bgPopupDay[pkg] == day) return
        bgPopupDay[pkg] = day
        alert(
            this, FwAlert.Kind.SEGUNDO_PLANO, "fw:bg:$pkg", "🌙 $label tentou sair em segundo plano",
            "Barrei: ele só tem internet com o app na tela.", HelioPopup.Tone.INFO,
        )
    }

    // ---------- rede confiável e DNS privado (1.68.0) ----------
    private val nets = java.util.concurrent.ConcurrentHashMap<Network, NetworkCapabilities>()
    private val links = java.util.concurrent.ConcurrentHashMap<Network, LinkProperties>()
    private var netCb: ConnectivityManager.NetworkCallback? = null
    private val releaseEnd = Runnable {
        if (instance !== this) return@Runnable
        if (trustedOnly(this).isNotEmpty() && verdict(this).level == TrustLogic.Level.ESTRANHA) {
            note(this, "⏱️ Acabaram os 30 minutos: os protegidos voltaram a ficar sem internet neste Wi-Fi (${verdict(this).why}).")
        }
        configure()
    }

    /**
     * O Android avisa cada mudança de rede (sem contar VPN). Com a localização liberada, o aviso traz o nome do Wi-Fi e o
     * ponto de acesso; sem ela, o Wi-Fi fica como não confiável (melhor sobrar proteção).
     */
    private fun watchNet() {
        if (netCb != null) return
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        val cb = if (Build.VERSION.SDK_INT >= 31) object : ConnectivityManager.NetworkCallback(ConnectivityManager.NetworkCallback.FLAG_INCLUDE_LOCATION_INFO) {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { nets[network] = caps; netChanged() }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { links[network] = lp; netChanged() }
            override fun onLost(network: Network) { nets.remove(network); links.remove(network); netChanged() }
        } else object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { nets[network] = caps; netChanged() }
            override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) { links[network] = lp; netChanged() }
            override fun onLost(network: Network) { nets.remove(network); links.remove(network); netChanged() }
        }
        // o pedido padrão já deixa VPN de fora (inclusive o próprio portão)
        if (runCatching { cm.registerNetworkCallback(NetworkRequest.Builder().build(), cb, main) }.isSuccess) netCb = cb
    }

    private fun unwatchNet() {
        netCb?.let { cb -> runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } }
        netCb = null
        nets.clear()
        links.clear()
        main.removeCallbacks(releaseEnd)
    }

    private var netPosted = false

    /** Vários avisos chegam juntos numa troca de rede: junta tudo em uma leitura, meio segundo depois. */
    private fun netChanged() {
        if (netPosted) return
        netPosted = true
        main.postDelayed({ netPosted = false; if (instance === this) onNetChange() }, 500)
    }

    private fun onNetChange() {
        val rows = nets.entries.mapNotNull { (n, c) -> kindOf(c)?.let { Triple(n, it.first, it.second) } }
        val kind = TrustLogic.pick(rows.map { it.second to it.third })
        val chosen = rows.filter { it.second == kind }.sortedByDescending { it.third }.firstOrNull()?.first
        val now = when (kind) {
            TrustLogic.Kind.WIFI -> {
                val fromCaps = if (Build.VERSION.SDK_INT >= 31) chosen?.let { nets[it]?.transportInfo as? WifiInfo } else null
                @Suppress("DEPRECATION")
                val info = fromCaps?.takeIf { TrustLogic.cleanSsid(it.ssid) != null }
                    ?: runCatching { applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo }.getOrNull()
                wifiNow(info)
            }
            else -> TrustLogic.Now(kind)
        }
        val old = trust
        val v = TrustLogic.judge(now, spots(this))
        netNow = now
        trust = v
        if (old == null || old.level != v.level || old.why != v.why) announceTrust(old, v)
        chosen?.let { links[it] }?.let { lp -> checkDns(TrustLogic.dns(lp.isPrivateDnsActive, lp.privateDnsServerName)) }
        if (running && !total(this) && !rebuildAsked && gateNow(this) != gated) {
            rebuildAsked = true
            main.post { configure() }
        }
    }

    /** Conta a troca de rede só quando ela muda alguma coisa para os protegidos. */
    private fun announceTrust(old: TrustLogic.Verdict?, v: TrustLogic.Verdict) {
        val list = trustedOnly(this)
        if (list.isEmpty()) return
        val names = list.map { labelFor(it) }.sorted()
        val who = names.take(3).joinToString(", ") + if (names.size > 3) " e mais ${names.size - 3}" else ""
        val wasCut = old?.level == TrustLogic.Level.ESTRANHA
        if (v.level == TrustLogic.Level.ESTRANHA) {
            if (TrustLogic.released(releaseUntil(this), System.currentTimeMillis())) {
                note(this, "🏦 Wi-Fi não confiável (${v.why}), mas a liberação de 30 min está valendo: $who seguem com internet.")
                return
            }
            val p = prefs(this)
            val sig = v.why.hashCode()
            val at = System.currentTimeMillis()
            note(this, "🏦 Cortei $who: ${v.why}. Use os dados móveis, ou libere por 30 min com a digital.")
            // o mesmo motivo não vira outro aviso em menos de 10 min (o chat Firewall recebe sempre)
            if (p.getInt("trustSig", 0) == sig && at - p.getLong("trustAt", 0L) < 10 * 60_000L) return
            p.edit().putInt("trustSig", sig).putLong("trustAt", at).apply()
            // 1.86.0: Wi-Fi só fora da lista fica no chat; possível clone do seu Wi-Fi é risco e vai para a barra
            val kind = FwAlert.wifi(v)
            alert(
                this, kind, "fw:confiavel",
                if (kind == FwAlert.Kind.WIFI_CLONE) "🚨 Possível Wi-Fi clone: protegidos sem internet" else "🏦 Wi-Fi não confiável: protegidos sem internet",
                "$who ficaram sem internet: ${v.why}." + (if (kind == FwAlert.Kind.WIFI_CLONE) " Se não reconhece este ponto, desconecte e use os dados móveis." else " Use os dados móveis, ou libere por 30 min com a digital no chat Firewall."),
                if (kind == FwAlert.Kind.WIFI_CLONE) HelioPopup.Tone.BAD else HelioPopup.Tone.WARN,
                listOf(HelioPopup.Btn.Ask("Abrir chat Firewall", ASK_OPEN), HelioPopup.Btn.WifiPanel("Trocar de rede")),
            )
        } else if (wasCut) {
            note(this, "✓ Rede confiável de novo (${v.level.label}): $who voltaram a ter internet.")
        }
    }

    /** DNS privado: avisa quando a rede passa a impedir (na barra) ou quando ele está desligado (no chat, uma vez por dia). */
    private fun checkDns(d: TrustLogic.Dns) {
        val before = dnsNow
        dnsNow = d
        if (before == d) return
        val text = TrustLogic.dnsNote(d) ?: return
        val p = prefs(this)
        val at = System.currentTimeMillis()
        val gap = if (d == TrustLogic.Dns.BLOQUEADO) 6 * 3600_000L else 24 * 3600_000L
        if (at - p.getLong("dnsAt:${d.name}", 0L) < gap) return
        p.edit().putLong("dnsAt:${d.name}", at).apply()
        note(this, (if (d == TrustLogic.Dns.BLOQUEADO) "⚠️ " else "🔎 ") + text)
        // DNS desligado é só do chat; rede impedindo o DNS privado pode ser alguém no meio: risco, vai para a barra
        if (d == TrustLogic.Dns.BLOQUEADO) alert(
            this, FwAlert.Kind.DNS_IMPEDIDO, "fw:dns", "⚠️ Esta rede está impedindo o DNS privado", text,
            HelioPopup.Tone.WARN, listOf(HelioPopup.Btn.Ask("Abrir chat Firewall", ASK_OPEN), HelioPopup.Btn.WifiPanel("Trocar de rede")),
        )
    }

    private fun labelFor(pkg: String): String =
        runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)

    /** Protegido tentou sair por um Wi-Fi não confiável: só o chat Firewall (o primeiro na hora, depois um resumo a cada 10 min). */
    private fun onTrustHit(pkg: String, label: String, host: String, port: Int, now: Long) {
        val key = "trust:$pkg"
        sinceNotice[key] = (sinceNotice[key] ?: 0) + 1
        if (!FwLogic.due(lastNotice[key], now)) return
        val count = sinceNotice.remove(key) ?: 1
        lastNotice[key] = now
        val where = FwLogic.portName(port).let { if (it.isEmpty()) "" else " ($it)" }
        val many = if (count > 1) " $count tentativas desde o último aviso." else ""
        note(this, "🏦 $label tentou sair por um Wi-Fi não confiável ($host$where) e eu barrei.$many")
    }

    /** De qual app é a conexão. O Android só responde para TCP e UDP; a resposta fica guardada por meio minuto. */
    private fun owner(proto: Int, src: ByteArray, sport: Int, dst: ByteArray, dport: Int, now: Long): String {
        val only = gated.singleOrNull()?.takeIf { !total(this) }
        if (proto != FwLogic.TCP && proto != FwLogic.UDP) return only ?: UNKNOWN
        val key = (proto.toLong() shl 32) or (sport.toLong() shl 16) or ((now / 30_000) and 0xFFFFL)
        return owners.getOrPut(key) {
            if (owners.size > 500) owners.clear()
            val uid = runCatching {
                getSystemService(ConnectivityManager::class.java).getConnectionOwnerUid(
                    proto, InetSocketAddress(InetAddress.getByAddress(src), sport), InetSocketAddress(InetAddress.getByAddress(dst), dport),
                )
            }.getOrDefault(-1)
            val names = if (uid > 0) runCatching { packageManager.getPackagesForUid(uid) }.getOrNull().orEmpty() else emptyArray()
            val mine = gated
            // a busca de endereço (DNS) às vezes sai em nome do sistema: aí vale o único app bloqueado, se for só um
            names.firstOrNull { it in mine } ?: only ?: names.firstOrNull() ?: UNKNOWN
        }
    }

    private fun note(text: String): Notification {
        val open = packageManager.getLaunchIntentForPackage(packageName)?.let {
            PendingIntent.getActivity(this, 79, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_monitor)
            .setContentTitle("Firewall do Hélio")
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(open)
        // 1.64.0: tranquilo (de prontidão ou com apps barrados) ganha o cenário do Hélio com ele de guarda;
        // bloqueio geral, avisos e erros continuam no padrão do Android, para chamar atenção
        val calm = com.coffeelabs.monitor.control.HelioCardLogic.firewallCalm(text, runCatching { total(this) }.getOrDefault(false))
        if (calm) runCatching {
            val card = com.coffeelabs.monitor.control.HelioCard
            b.setStyle(Notification.DecoratedCustomViewStyle())
                .setCustomContentView(card.calmShort(this, "Firewall do Hélio", text))
                .setCustomBigContentView(card.calm(this, "Firewall do Hélio", text))
        }.onFailure { b.setStyle(Notification.BigTextStyle().bigText(text)) }
        else b.setStyle(Notification.BigTextStyle().bigText(text))
        return b.build()
    }

    /** Aviso fixo (o Android exige enquanto o serviço roda). O tipo "isento" vale para apps de VPN. */
    private fun foreground(n: Notification) {
        runCatching {
            if (Build.VERSION.SDK_INT >= 34) startForeground(NOTE_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            else startForeground(NOTE_ID, n)
        }.onFailure { lastError = "aviso fixo recusado: ${it.message}" }
    }
}

private const val UNKNOWN = "?"
