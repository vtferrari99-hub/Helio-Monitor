package com.coffeelabs.monitor.guard

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.coffeelabs.monitor.MainActivity
import java.text.Normalizer

/**
 * Hélio Toque: toca nos botões das Configurações por você.
 *
 * Travas de segurança:
 * - só enxerga as Configurações (lista fixa de pacotes no XML), nunca outros apps;
 * - só faz as ações desta lista (nada livre);
 * - cada ação só começa depois da sua digital/PIN (o Hélio pede antes);
 * - PIN/digital que o Android pedir no meio aparece para VOCÊ digitar (o Hélio não lê a tela de bloqueio);
 * - se não achar o botão em 12 s, desiste e te avisa;
 * - a Trava do Hélio desliga este serviço na hora.
 */
object HelioTouch {

    const val DECO = "com.tplink.tpm5"
    private val SETTINGS = setOf(
        "com.android.settings", "com.samsung.android.lool", "com.samsung.android.sm.devicesecurity",
        "com.android.permissioncontroller", "com.google.android.permissioncontroller",
        // telas da Samsung que abrem a partir das Configurações (o Bloqueador automático é o "rampart")
        "com.samsung.android.rampart", "com.samsung.android.privacydashboard", "com.samsung.android.sm",
        "com.samsung.android.settings", "com.android.nfc", "com.samsung.android.app.telephonyui",
    )

    enum class Task(val title: String) {
        AUTO_BLOCKER_OFF("desligar o Bloqueador automático"),
        AUTO_BLOCKER_ON("religar o Bloqueador automático"),
        INSTALL_FROM_HELIO("liberar a instalação de apps pelo Hélio"),
        WRITE_SETTINGS("autorizar o Hélio a mudar brilho e tela"),
        WIFI_ON("ligar o Wi-Fi"),
        WIFI_OFF("desligar o Wi-Fi"),
        BT_ON("ligar o Bluetooth"),
        BT_OFF("desligar o Bluetooth"),
        NFC_ON("ligar o NFC"),
        NFC_OFF("desligar o NFC"),
        /** Só para o corte total da Trava: derruba também a rede da operadora. Não existe a tarefa de desligar (isso é com você). */
        AIRPLANE_ON("ligar o modo avião"),
        /** Modo discreto: uma aprovação sua, e o Hélio desliga em sequência o Bluetooth e o NFC ([discreetTasks]). Só corta. */
        DISCREET("entrar no modo discreto (desligar Bluetooth e NFC)"),
        DECO_BLOCK("bloquear o aparelho no app Deco"),
        /** 1.70.0: desliga a depuração USB nas Opções do desenvolvedor (só desliga; ligar é com você). */
        ADB_OFF("desligar a depuração USB"),
        /** 1.70.0: trava USB do chat USBc. Uma digital: religa o Bloqueador automático e desliga a depuração USB ([UsbGuard.lockTasks]). */
        USB_LOCK("ligar a trava USB"),
        /** 1.70.0: pausa a trava USB (desliga o Bloqueador automático); ela volta sozinha em 10 minutos. */
        USB_UNLOCK("desligar a trava USB por 10 minutos");

        /** Só nesses apps o Hélio Toque pode tocar durante esta ação. */
        val packages: Set<String> get() = if (this == DECO_BLOCK) setOf(DECO) else SETTINGS
        /** Esta ação pode tocar nesse app? Configurações inclui as telas de ajustes/segurança da Samsung. */
        fun allows(pkg: String): Boolean = pkg in packages || (this != DECO_BLOCK &&
            (pkg.startsWith("com.android.settings") || pkg.startsWith("com.samsung.android.settings") ||
                (pkg.startsWith("com.samsung.android.") && listOf("rampart", "security", "privacy", "permission").any { it in pkg })))
        /** Tempo máximo da ação inteira. */
        val maxMs: Long get() = if (this == DECO_BLOCK) 150_000L else 90_000L
    }

    /**
     * 0.91.0: pedido de Toque que chega por fora da conversa (botão de um aviso do Hélio) só vale com a chave sorteada
     * no celular, que fica na pasta privada do Hélio. Outro app não tem a chave, então não consegue pedir um Toque.
     */
    fun keyMatches(given: String?, key: String?): Boolean =
        given != null && key != null && key.length >= 32 &&
            java.security.MessageDigest.isEqual(given.toByteArray(Charsets.UTF_8), key.toByteArray(Charsets.UTF_8))

    /** "DECO_BLOCK|192.168.68.104|TV" → (tarefa, argumentos). */
    fun parse(task: String): Pair<Task, List<String>>? {
        val parts = task.split('|')
        val t = runCatching { Task.valueOf(parts[0]) }.getOrNull() ?: return null
        return t to parts.drop(1)
    }

    /**
     * Um passo. Cada passo só age se a tela estiver como o Hélio espera ("tudo no lugar"):
     * - Tap: toca num item pelo texto. [changes] = muda algo de verdade (conta para "nada foi alterado").
     *   [verified] = só toca se o passo anterior confirmou o aparelho certo nesta tela.
     * - Switch: deixa um interruptor ligado/desligado, só se achar o texto dele na tela.
     * - Expect: confere que um texto está na tela (sem tocar).
     * - FindClient: no app Deco, abre cada aparelho da lista até achar o endereço certo.
     */
    sealed class Step(val what: String) {
        class Tap(vararg val labels: String, val optional: Boolean = false, val changes: Boolean = false, val verified: Boolean = false, val waitMs: Long = 4_000, val exact: Boolean = false) :
            Step("tocar em \"${labels.first()}\"")
        /** [strict] = só o interruptor da linha que tem o texto (nunca o primeiro da tela). Usado onde há muitos interruptores (Opções do desenvolvedor). */
        class Switch(val on: Boolean, vararg val labels: String, val strict: Boolean = false) : Step("${if (on) "ligar" else "desligar"} \"${labels.first()}\"")
        class Expect(vararg val labels: String, val optional: Boolean = false) : Step("conferir \"${labels.first()}\" na tela")
        class FindClient(val ip: String, val name: String?) : Step("achar o aparelho $ip na lista do Deco")
    }

    /** Antes de começar: tudo no lugar? Devolve o motivo se não estiver (nada é tocado). */
    fun preflight(ctx: Context, t: Task, args: List<String>): String? {
        if (HelioTouchService.instance == null) return "o Hélio Toque está desligado"
        if (t == Task.DISCREET) {
            // cadeia: basta que pelo menos uma das telas (Bluetooth ou NFC) exista neste celular
            if (discreetTasks.none { sub -> plan(ctx, sub, emptyList())?.first?.resolveActivity(ctx.packageManager) != null }) return "essas telas não existem neste celular"
        } else if (t == Task.USB_LOCK || t == Task.USB_UNLOCK) {
            // cadeia da trava USB: todas as telas que ela vai abrir têm de existir neste celular
            val subs = if (t == Task.USB_LOCK) UsbGuard.lockTasks(ctx) else listOf(Task.AUTO_BLOCKER_OFF)
            if (subs.any { sub -> plan(ctx, sub, emptyList())?.first?.resolveActivity(ctx.packageManager) == null }) return "essas telas não existem neste celular"
        } else if (t == Task.DECO_BLOCK) {
            val ip = args.getOrNull(0)
            if (ip == null || !com.coffeelabs.monitor.data.LanLogic.isPrivate(ip)) return "endereço do aparelho inválido"
            if (ctx.packageManager.getLaunchIntentForPackage(DECO) == null) return "o app Deco não está instalado"
            if (!HelioTouchService.watches(DECO)) return "o Hélio Toque ainda não enxerga o app Deco (desligue e ligue o Hélio Toque de novo)"
        } else {
            val (intent, _) = plan(ctx, t, args) ?: return "ação desconhecida"
            if (intent.resolveActivity(ctx.packageManager) == null) return "essa tela não existe neste celular"
        }
        return null
    }

    private fun plan(ctx: Context, t: Task, args: List<String>): Pair<Intent, List<Step>>? = when (t) {
        Task.AUTO_BLOCKER_OFF, Task.AUTO_BLOCKER_ON -> Intent(Settings.ACTION_SECURITY_SETTINGS) to listOf(
            Step.Tap("bloqueador automatico", "auto blocker", waitMs = 12_000),
            Step.Switch(t == Task.AUTO_BLOCKER_ON, "bloqueador automatico", "auto blocker", "ativado", "desativado", "on", "off"),
            Step.Tap("desativar", "desligar", "turn off", optional = true, changes = true),
        )
        Task.INSTALL_FROM_HELIO -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")) to listOf(
            Step.Switch(true, "permitir desta fonte", "permitir a partir desta fonte", "allow from this source", "permitir"),
        )
        Task.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${ctx.packageName}")) to listOf(
            Step.Switch(true, "permitir modificacao", "permitir alteracao", "modificar configuracoes", "allow modifying", "permitir"),
        )
        Task.WIFI_ON, Task.WIFI_OFF -> Intent(Settings.ACTION_WIFI_SETTINGS) to listOf(Step.Switch(t == Task.WIFI_ON, "wi-fi", "ligado", "desligado", "on", "off"))
        Task.BT_ON, Task.BT_OFF -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS) to listOf(Step.Switch(t == Task.BT_ON, "bluetooth", "ligado", "desligado", "on", "off"))
        Task.NFC_ON, Task.NFC_OFF -> Intent(Settings.ACTION_NFC_SETTINGS) to listOf(Step.Switch(t == Task.NFC_ON, "nfc", "ligado", "desligado", "on", "off"))
        // Samsung chama de "Modo Avião" (ou "Modo Offline" nas versões antigas)
        Task.AIRPLANE_ON -> Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS) to listOf(
            Step.Switch(true, "modo aviao", "modo offline", "airplane mode", "flight mode", "ativado", "desativado", "ligado", "desligado", "on", "off"),
        )
        // só o interruptor da linha "Depuração USB" (a tela tem dezenas de interruptores; o primeiro é o das Opções inteiras)
        Task.ADB_OFF -> Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) to listOf(
            Step.Switch(false, "depuracao usb", "usb debugging", strict = true),
        )
        // cadeia de ações: cada passo tem o próprio plano (BT_OFF, NFC_OFF; AUTO_BLOCKER_ON, ADB_OFF)
        Task.DISCREET, Task.USB_LOCK, Task.USB_UNLOCK -> null
        Task.DECO_BLOCK -> {
            val ip = args.getOrNull(0)
            val launch = ctx.packageManager.getLaunchIntentForPackage(DECO)
            if (ip == null || launch == null) null
            else launch to listOf(
                Step.Tap("clientes", "clients", "dispositivos", "devices", optional = true, waitMs = 10_000),
                Step.Tap("ver todos", "view all", "mais clientes", optional = true, waitMs = 3_000),
                Step.FindClient(ip, args.getOrNull(1)?.takeIf { it.isNotBlank() }),
                // texto exato: nunca toca em "Desbloquear" por engano
                Step.Tap("bloquear", "block", "bloquear cliente", "block client", "bloquear dispositivo", "block device", changes = true, verified = true, waitMs = 8_000, exact = true),
                Step.Tap("bloquear", "block", "confirmar", "confirm", "sim", "yes", "ok", optional = true, changes = true, waitMs = 4_000, exact = true),
                Step.Expect("desbloquear", "unblock", "bloqueado", "blocked", "lista de bloqueio", "blocklist", optional = true),
            )
        }
    }

    /** O serviço está ligado em Acessibilidade? */
    fun enabled(ctx: Context): Boolean {
        val me = ComponentName(ctx, HelioTouchService::class.java).flattenToString()
        val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
        return list.split(':').any { it.equals(me, ignoreCase = true) }
    }

    // ---------- só para a Trava: desligar Wi-Fi, Bluetooth e NFC em sequência (e, no corte total, ligar o modo avião) ----------
    private val queue = ArrayDeque<Task>()
    @Volatile private var chainDone: (() -> Unit)? = null

    /** Uma cadeia está rodando? (aí o serviço não volta ao Hélio entre um passo e outro) */
    internal fun chaining() = chainDone != null

    /**
     * Usado SÓ pela Trava (você já confirmou ao acionar): apenas CORTA conexões (Wi-Fi, Bluetooth, NFC).
     * [total] = corte total: por último liga o modo avião, que derruba também os dados móveis, ligações e SMS.
     * Nunca abre conexão nenhuma nem mexe em permissões sem a sua digital.
     */
    fun runPanicChain(ctx: Context, total: Boolean = false, done: () -> Unit): Boolean = runChain(ctx, panicTasks(total), done = done)

    /** O que o modo discreto desliga, em ordem. Só corta: nunca liga nada. */
    val discreetTasks: List<Task> = listOf(Task.BT_OFF, Task.NFC_OFF)

    /** Ações que só CORTAM uma conexão: as únicas que podem entrar numa cadeia. */
    private val cutOnly = setOf(Task.WIFI_OFF, Task.BT_OFF, Task.NFC_OFF, Task.AIRPLANE_ON)

    /** 1.70.0: o que a trava USB pode fazer numa cadeia: ligar o Bloqueador e desligar a depuração (proteger), ou só desligar o Bloqueador (pausa). */
    private val usbLockOnly = setOf(Task.AUTO_BLOCKER_ON, Task.ADB_OFF)
    private val usbUnlockOnly = setOf(Task.AUTO_BLOCKER_OFF)

    private fun runChain(ctx: Context, tasks: List<Task>, allowed: Set<Task> = cutOnly, done: () -> Unit): Boolean {
        if (HelioTouchService.instance == null) return false
        if (tasks.isEmpty() || tasks.any { it !in allowed }) return false
        synchronized(queue) {
            queue.clear()
            queue.addAll(tasks)
        }
        chainDone = done
        next(ctx)
        return true
    }

    /** O que a Trava corta, em ordem: primeiro o que já é certo, por último o modo avião (se pedido). */
    fun panicTasks(total: Boolean): List<Task> =
        listOf(Task.WIFI_OFF, Task.BT_OFF, Task.NFC_OFF) + if (total) listOf(Task.AIRPLANE_ON) else emptyList()

    internal fun next(ctx: Context) {
        val t = synchronized(queue) { queue.removeFirstOrNull() }
        if (t == null) {
            HelioTouchService.instance?.hideCurtain()
            val d = chainDone
            chainDone = null
            d?.invoke()
            return
        }
        if (!runApproved(ctx, t)) next(ctx)
    }

    /** Resultado para a conversa. */
    @Volatile var listener: ((Task, Boolean, String) -> Unit)? = null

    @Volatile internal var job: Job? = null

    internal class Job(val task: Task, val steps: List<Step>, var started: Long) {
        val created = started
        var index = 0
        var lastClick = 0L
        /** Quantos toques que mudam algo já foram feitos (para dizer "nada foi alterado"). */
        var changes = 0
        /** FindClient confirmou o aparelho certo nesta tela (e nada foi tocado depois). */
        var verified = false
        val tried = HashSet<String>()
        var inDetail = false
        var detailAt = 0L
        var lastSeen = ""
    }

    /**
     * Começa a ação. Só pode ser chamado depois da aprovação com digital/PIN
     * (o MainActivity pede antes de chamar) — ou pela Trava, que só desliga.
     */
    fun runApproved(ctx: Context, t: Task, args: List<String> = emptyList()): Boolean {
        val svc = HelioTouchService.instance ?: return false
        if (preflight(ctx, t, args) != null) return false
        // modo discreto: a mesma aprovação vale para a cadeia inteira; no fim volta para o Hélio e conta na conversa
        if (t == Task.DISCREET) {
            // outra ação do Hélio Toque em andamento (ou a Trava): não atropela
            if (job != null || chaining()) return false
            val app = ctx.applicationContext
            return runChain(app, discreetTasks) {
                HelioTouchService.instance?.backToHelio()
                // confere o resultado de verdade, em vez de supor que deu certo
                val left = com.coffeelabs.monitor.data.GuardLogic.canCut(Discreet.state(app))
                if (left.isEmpty()) listener?.invoke(Task.DISCREET, true, "feito")
                else listener?.invoke(Task.DISCREET, false, "ainda ficou ligado: ${left.joinToString(" e ")}.")
            }
        }
        // 1.70.0: trava USB (a sua digital já foi pedida). Ligar: o Hélio passa a vigiar na hora e o Toque põe o
        // Bloqueador e a depuração no lugar. Desligar: pausa de 10 min e o Toque desliga o Bloqueador.
        if (t == Task.USB_LOCK || t == Task.USB_UNLOCK) {
            if (job != null || chaining()) return false
            val app = ctx.applicationContext
            if (t == Task.USB_UNLOCK) {
                UsbGuard.setOn(app, false)
                return runChain(app, listOf(Task.AUTO_BLOCKER_OFF), usbUnlockOnly) {
                    HelioTouchService.instance?.backToHelio()
                    val off = UsbGuard.lock(app).blocker == false
                    listener?.invoke(Task.USB_UNLOCK, off, if (off) "feito" else "a trava do Hélio pausou, mas não confirmei o Bloqueador desligado")
                }
            }
            UsbGuard.setOn(app, true)
            val tasks = UsbGuard.lockTasks(app)
            if (tasks.isEmpty()) { listener?.invoke(Task.USB_LOCK, true, "o Bloqueador e a depuração já estavam no lugar"); return true }
            return runChain(app, tasks, usbLockOnly) {
                HelioTouchService.instance?.backToHelio()
                // confere de verdade em vez de supor
                val left = buildList {
                    if (UsbGuard.lock(app).blocker != true) add("o Bloqueador automático")
                    if (UsbGuard.adbOn(app)) add("a depuração USB")
                }
                if (left.isEmpty()) listener?.invoke(Task.USB_LOCK, true, "feito")
                else listener?.invoke(Task.USB_LOCK, false, "a trava do Hélio ligou, mas ainda ficou fora do lugar: ${left.joinToString(" e ")}.")
            }
        }
        val (intent, steps) = plan(ctx, t, args) ?: return false
        job = Job(t, steps, System.currentTimeMillis())
        svc.showCurtain(t.title) // a tela continua sendo o Hélio enquanto ele toca por baixo
        runCatching { svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or (if (t == Task.DECO_BLOCK) 0 else Intent.FLAG_ACTIVITY_NO_HISTORY))) }
            .onFailure { job = null; svc.hideCurtain(); return false }
        svc.kick()
        return true
    }

    /** Cortina do Hélio por cima das outras telas enquanto ele toca (ligada por padrão). */
    fun curtainOn(ctx: Context) = ctx.getSharedPreferences("helio_touch", Context.MODE_PRIVATE).getBoolean("curtain", true)
    fun setCurtainOn(ctx: Context, on: Boolean) { ctx.getSharedPreferences("helio_touch", Context.MODE_PRIVATE).edit().putBoolean("curtain", on).apply() }

    fun norm(s: CharSequence?): String =
        com.coffeelabs.monitor.util.HelioText.plain(s?.toString().orEmpty()).trim()

    /** O texto mostra exatamente esse endereço? (192.168.68.10 não pode bater com .104) */
    fun showsIp(text: String, ip: String) = Regex("(?<![\\d.])" + Regex.escape(ip) + "(?![\\d])").containsMatchIn(text)
}

class HelioTouchService : AccessibilityService() {

    companion object {
        @Volatile var instance: HelioTouchService? = null

        /** O serviço enxerga esse app? (lista de pacotes do XML) */
        fun watches(pkg: String): Boolean = instance?.serviceInfo?.packageNames?.contains(pkg) == true
    }

    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (HelioTouch.job == null) return
            step()
            if (HelioTouch.job != null) handler.postDelayed(this, 200)
            else hideCurtain() // segurança: sem ação em andamento, a cortina nunca fica na tela
        }
    }
    private var scrolls = 0

    override fun onServiceConnected() {
        instance = this
        // "abrir ao desbloquear": este serviço é quem fica acordado para perceber o desbloqueio
        UnlockOpen.attach(this)
        // 1.70.0: guarda USB (teclado no cabo, modo do cabo, depuração); este serviço fica acordado
        UsbGuard.attach(this)
    }

    override fun onDestroy() { UnlockOpen.detach(this); hideCurtain(); instance = null; super.onDestroy() }

    // ---------- cortina: a interface continua sendo o Hélio ----------
    private var curtain: android.view.View? = null
    private var curtainStep: android.widget.TextView? = null

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /**
     * Cobre a tela com o Hélio enquanto ele toca no outro app por baixo. Mostra o passo atual
     * (nada é escondido de você) e tem "Cancelar". Some sozinha se o Android pedir PIN/digital.
     */
    fun showCurtain(title: String) {
        if (curtain != null || !HelioTouch.curtainOn(this)) return
        runCatching {
            val white = 0xFFFFFFFF.toInt()
            val col = android.widget.LinearLayout(this).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                gravity = android.view.Gravity.CENTER
                setPadding(dp(32), dp(32), dp(32), dp(32))
                addView(android.widget.ImageView(this@HelioTouchService).apply { setImageResource(com.coffeelabs.monitor.R.drawable.helio_orb) }, android.widget.LinearLayout.LayoutParams(dp(150), dp(150)))
                addView(android.widget.TextView(this@HelioTouchService).apply {
                    text = "Hélio está cuidando disso"; setTextColor(white); textSize = 20f; gravity = android.view.Gravity.CENTER
                    typeface = android.graphics.Typeface.DEFAULT_BOLD; setPadding(0, dp(22), 0, dp(6))
                })
                addView(android.widget.TextView(this@HelioTouchService).apply {
                    text = title.replaceFirstChar { it.uppercase() }; setTextColor(0xFFBEE4FF.toInt()); textSize = 15f; gravity = android.view.Gravity.CENTER
                })
                addView(android.widget.TextView(this@HelioTouchService).apply {
                    text = "começando…"; setTextColor(0xFF8FB4E8.toInt()); textSize = 13f; gravity = android.view.Gravity.CENTER; setPadding(0, dp(14), 0, dp(28))
                    curtainStep = this
                })
                addView(android.widget.TextView(this@HelioTouchService).apply {
                    text = "Cancelar"; setTextColor(white); textSize = 15f; gravity = android.view.Gravity.CENTER
                    setPadding(dp(28), dp(12), dp(28), dp(12))
                    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(26).toFloat(); setColor(0x333D8BFF); setStroke(dp(1), 0x883D8BFF.toInt()) }
                    setOnClickListener { HelioTouch.job?.let { j -> fail(j, "você cancelou") } ?: hideCurtain() }
                })
            }
            val root = android.widget.FrameLayout(this).apply {
                setBackgroundColor(0xFF061022.toInt())
                addView(col, android.widget.FrameLayout.LayoutParams(android.view.ViewGroup.LayoutParams.MATCH_PARENT, android.view.ViewGroup.LayoutParams.MATCH_PARENT))
            }
            val lp = android.view.WindowManager.LayoutParams(
                android.view.WindowManager.LayoutParams.MATCH_PARENT, android.view.WindowManager.LayoutParams.MATCH_PARENT,
                android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                // não pega o foco (o app de baixo continua sendo a "janela ativa"), mas segura os toques na tela
                android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                android.graphics.PixelFormat.OPAQUE,
            )
            getSystemService(android.view.WindowManager::class.java).addView(root, lp)
            curtain = root
        }
    }

    fun hideCurtain() {
        val v = curtain ?: return
        curtain = null; curtainStep = null
        runCatching { getSystemService(android.view.WindowManager::class.java).removeView(v) }
    }

    private fun curtainState(visible: Boolean, text: String? = null) {
        val v = curtain ?: return
        val want = if (visible) android.view.View.VISIBLE else android.view.View.GONE
        if (v.visibility != want) v.visibility = want
        if (text != null && curtainStep?.text?.toString() != text) curtainStep?.text = text
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // sem ação pedida por você, o Hélio Toque não faz nada
        if (HelioTouch.job != null) step()
    }

    fun kick() { scrolls = 0; handler.removeCallbacks(tick); handler.postDelayed(tick, 350) }

    /** Traz o Hélio de volta para a frente (fim de uma cadeia de ações). */
    fun backToHelio() {
        handler.postDelayed({
            runCatching {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }, 250)
    }

    private fun finish(ok: Boolean, msg: String) {
        val job = HelioTouch.job ?: return
        HelioTouch.job = null
        handler.removeCallbacks(tick)
        // 1.70.0: a trava USB guarda o que o Toque conferiu (Bloqueador ligado ou desligado)
        runCatching { UsbGuard.onTouch(this, job.task, ok) }
        HelioTouch.listener?.invoke(job.task, ok, msg)
        // cadeia da Trava: segue para o próximo passo sem voltar ao Hélio
        if (HelioTouch.chaining()) {
            handler.postDelayed({ HelioTouch.next(this) }, 450)
            return
        }
        // falhou no app Deco: fica na tela para você terminar à mão; senão, volta para o Hélio
        if (!ok && job.task == HelioTouch.Task.DECO_BLOCK) { hideCurtain(); return }
        handler.postDelayed({
            runCatching {
                startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_SINGLE_TOP))
            }
        }, if (ok) 250 else 120)
        // a cortina só sai depois que o Hélio voltou para a frente
        handler.postDelayed({ hideCurtain() }, 700)
    }

    /** Parou: diz em que passo, o que viu na tela e se algo chegou a mudar. */
    private fun fail(job: HelioTouch.Job, why: String) {
        val s = job.steps.getOrNull(job.index)
        val changed = if (job.changes == 0) "Nada foi alterado." else "Atenção: já tinha feito ${job.changes} toque(s) que mudam algo; confira na tela."
        finish(false, "parei no passo ${job.index + 1} de ${job.steps.size} (${s?.what ?: "fim"}): $why. $changed" +
            (if (job.lastSeen.isNotBlank()) " Na tela eu via: ${job.lastSeen}." else ""))
    }

    private fun all(root: AccessibilityNodeInfo?): List<AccessibilityNodeInfo> {
        val out = ArrayList<AccessibilityNodeInfo>()
        fun walk(n: AccessibilityNodeInfo?, d: Int) {
            if (n == null || d > 40 || out.size > 600) return
            out += n
            for (i in 0 until n.childCount) walk(n.getChild(i), d + 1)
        }
        walk(root, 0)
        return out
    }

    /**
     * 1.70.0: o interruptor está na MESMA linha do texto? Sobe pelos pais até achar o texto; a linha só vale se tiver
     * um interruptor só (subir até a lista inteira acharia o texto em outra linha).
     */
    private fun ownRow(sw: AccessibilityNodeInfo, labels: Array<out String>): Boolean {
        var row = sw.parent
        var d = 0
        while (row != null && d < 4) {
            val sub = all(row).take(40)
            if (sub.count { it.isCheckable } > 1) return false
            if (sub.any { n -> val l = label(n); labels.any { it in l } }) return true
            row = row.parent; d++
        }
        return false
    }

    private fun label(n: AccessibilityNodeInfo) = HelioTouch.norm(n.text) + " " + HelioTouch.norm(n.contentDescription)

    /** Resumo do que está na tela (para o relatório de falha). */
    private fun seen(nodes: List<AccessibilityNodeInfo>) =
        nodes.mapNotNull { it.text?.toString()?.trim()?.takeIf { t -> t.length in 2..30 } }.distinct().take(6).joinToString(", ")

    private fun clickable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        var cur = n
        var d = 0
        while (cur != null && d < 6) { if (cur.isClickable) return cur; cur = cur.parent; d++ }
        return null
    }

    private fun scrollOnce(nodes: List<AccessibilityNodeInfo>): Boolean {
        if (scrolls >= 6) return false
        val s = nodes.firstOrNull { it.isScrollable } ?: return false
        scrolls++
        return s.performAction(AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)
    }

    /** Toque registrado: [changes] = mexe em algo de verdade. Qualquer toque desfaz a confirmação do aparelho. */
    private fun click(job: HelioTouch.Job, n: AccessibilityNodeInfo?, changes: Boolean): Boolean {
        val ok = n?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
        if (ok) {
            job.lastClick = System.currentTimeMillis()
            if (changes) job.changes++
            job.verified = false
        }
        return ok
    }

    private fun advance(job: HelioTouch.Job) { job.index++; scrolls = 0; job.started = System.currentTimeMillis() }

    private fun step() {
        val job = HelioTouch.job ?: return
        val now = System.currentTimeMillis()
        if (now - job.created > job.task.maxMs) { fail(job, "demorou demais"); return }
        val s = job.steps.getOrNull(job.index) ?: run { finish(true, "feito"); return }
        val limit = when (s) { is HelioTouch.Step.Tap -> s.waitMs; is HelioTouch.Step.FindClient -> 60_000L; else -> 12_000L }
        // tela fora do lugar (ex.: você digitando PIN): espera sem contar tempo
        val root = rootInActiveWindow ?: run { job.started = now; return }
        val pkg = root.packageName?.toString().orEmpty()
        if (pkg.contains("systemui") || pkg.contains("keyguard") || pkg.contains("biometric")) {
            job.started = now // você está digitando PIN/digital: espera sem contar tempo
            curtainState(false) // sai da frente para você digitar
            return
        }
        curtainState(true, "passo ${job.index + 1} de ${job.steps.size}: ${s.what}")
        // trava: só toca nos apps desta ação (Configurações, ou só o Deco)
        if (!job.task.allows(pkg)) {
            if (now - job.started > limit) fail(job, "abriu outra tela ($pkg) em vez da esperada")
            return
        }
        val nodes = all(root)
        job.lastSeen = seen(nodes)
        if (now - job.lastClick < 450) return // espera a tela responder ao último toque
        when (s) {
            is HelioTouch.Step.Tap -> {
                val target = nodes.firstOrNull { n ->
                    val hit = if (s.exact) {
                        val t = HelioTouch.norm(n.text); val d = HelioTouch.norm(n.contentDescription)
                        s.labels.any { it == t || it == d } && "desbloq" !in t && "unblock" !in t
                    } else { val l = label(n); s.labels.any { it in l } }
                    hit && clickable(n) != null
                }
                when {
                    // só toca em "Bloquear" se o aparelho certo foi confirmado nesta tela
                    target != null && s.verified && !job.verified -> fail(job, "não confirmei que esta é a tela do aparelho certo")
                    target != null -> { click(job, clickable(target), s.changes); advance(job) }
                    s.optional && now - job.started > s.waitMs -> advance(job)
                    !s.optional && now - job.started > s.waitMs -> fail(job, "não achei \"${s.labels.first()}\"")
                    !s.optional -> scrollOnce(nodes)
                }
            }
            is HelioTouch.Step.Expect -> {
                val hit = nodes.any { n -> val l = label(n); s.labels.any { it in l } }
                when {
                    hit -> advance(job)
                    now - job.started > 6_000 -> if (s.optional) finish(true, "toquei, mas não vi a confirmação; confira no app") else fail(job, "não vi \"${s.labels.first()}\"")
                    else -> scrollOnce(nodes)
                }
            }
            is HelioTouch.Step.FindClient -> findClient(job, s, nodes, now)
            is HelioTouch.Step.Switch -> {
                // caixa de confirmação ("Desativar?") aberta depois do toque: confirma
                val confirmLabels = job.steps.drop(job.index + 1).filterIsInstance<HelioTouch.Step.Tap>().flatMap { it.labels.toList() }
                if (confirmLabels.isNotEmpty()) {
                    val ok = nodes.firstOrNull { n -> n.isClickable && n.className?.toString()?.contains("Button") == true && confirmLabels.any { it in label(n) } }
                    if (ok != null) { click(job, ok, true); return }
                }
                if (now - job.started > limit) { fail(job, "não achei o interruptor de \"${s.labels.first()}\""); return }
                val switches = nodes.filter { it.isCheckable }
                if (switches.isEmpty()) { scrollOnce(nodes); return }
                // interruptor na mesma linha do texto; o "principal" (primeiro) só se a tela certa estiver aberta
                val rightScreen = nodes.any { n -> val l = label(n); s.labels.any { it in l } }
                val sw = if (s.strict) switches.firstOrNull { sw -> ownRow(sw, s.labels) }
                else switches.firstOrNull { sw ->
                    var row = sw.parent
                    var hit = false
                    var d = 0
                    while (row != null && d < 3 && !hit) {
                        hit = all(row).take(30).any { n -> val l = label(n); s.labels.any { it in l } }
                        row = row.parent; d++
                    }
                    hit
                } ?: (if (rightScreen) switches.first() else null)
                if (sw == null) { scrollOnce(nodes); return }
                if (sw.isChecked == s.on) {
                    // pronto: pula as confirmações que não apareceram
                    job.index = job.steps.size
                    finish(true, "feito")
                    return
                } else if (now - job.lastClick > 1_200) {
                    // um toque e espera a tela responder (não fica tocando sem parar)
                    click(job, if (sw.isClickable) sw else clickable(sw), true)
                }
            }
        }
        if (job.index >= job.steps.size && HelioTouch.job != null) finish(true, "feito")
    }

    /**
     * App Deco: abre cada aparelho da lista e confere o endereço na tela de detalhes.
     * Só segue (para o "Bloquear") quando o endereço mostrado é EXATAMENTE o pedido.
     */
    private fun findClient(job: HelioTouch.Job, s: HelioTouch.Step.FindClient, nodes: List<AccessibilityNodeInfo>, now: Long) {
        val screen = nodes.joinToString(" ") { (it.text ?: "").toString() + " " + (it.contentDescription ?: "") }
        if (HelioTouch.showsIp(screen, s.ip)) {
            job.verified = true
            job.inDetail = false
            advance(job)
            return
        }
        if (job.inDetail) {
            // abriu um aparelho e não era ele: volta para a lista
            if (now - job.detailAt > 1_300) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                job.inDetail = false
                job.lastClick = now
            }
            return
        }
        if (now - job.started > 60_000) { fail(job, "não achei o aparelho ${s.ip} na lista do Deco"); return }
        val skip = listOf("adicionar", "add", "convid", "guest", "ver todos", "view all", "configur", "setting", "mais", "more", "voltar", "back", "internet", "deco", "rede", "network", "bloquead", "blocked")
        val list = nodes.firstOrNull { it.isScrollable } ?: run { return }
        val rows = all(list).filter { it.isClickable && it != list }
            .map { it to label(it).ifBlank { all(it).take(8).joinToString(" ") { c -> label(c) }.trim() } }
            .filter { (_, l) -> l.length >= 2 && skip.none { w -> w in l } }
        val wanted = s.name?.let { HelioTouch.norm(it) }?.takeIf { it.length >= 3 }
        val next = (wanted?.let { w -> rows.firstOrNull { (_, l) -> w in l && l !in job.tried } } ?: rows.firstOrNull { (_, l) -> l !in job.tried })
        if (next == null) {
            if (!scrollOnce(nodes)) fail(job, "olhei todos os aparelhos da lista e nenhum tinha o endereço ${s.ip}")
            return
        }
        job.tried += next.second
        if (click(job, next.first, false)) { job.inDetail = true; job.detailAt = now }
    }
}
