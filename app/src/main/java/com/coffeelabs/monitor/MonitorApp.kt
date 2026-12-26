package com.coffeelabs.monitor

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.coffeelabs.monitor.work.MonitorWorker
import java.util.concurrent.TimeUnit

open class MonitorApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // estados de Compose dos objetos globais nascem aqui, na linha principal (ver StateWarmup)
        com.coffeelabs.monitor.ui.StateWarmup.run(this)
        // 1.87.0: confere uma vez, fora da tela, se o shader do buraco negro compila neste celular (só registra)
        if (android.os.Build.VERSION.SDK_INT >= 33) Thread({
            val ok = com.coffeelabs.monitor.ui.kit.HoleGpu.works()
            android.util.Log.i("HelioBuraco", if (ok) "shader do buraco negro: ok" else "shader do buraco negro: usando o desenho simples")
        }, "helio-buraco-teste").apply { isDaemon = true }.start()
        createChannels()
        // Storage: o módulo de dados sobe antes de tudo, para nenhum aviso ficar sem registro
        com.coffeelabs.monitor.store.HelioStore.init(this)
        val wm = WorkManager.getInstance(this)
        if (!agendarMonitor) {
            // App CoffeeLabs: sem coleta em segundo plano (o Hélio avulso da vitrine é quem monitora)
            wm.cancelUniqueWork(PERIODIC)
            return
        }
        wm.enqueueUniquePeriodicWork(
            PERIODIC,
            ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<MonitorWorker>(15, TimeUnit.MINUTES).build()
        )
        // varreduras surpresa e guarda de instalação
        com.coffeelabs.monitor.guard.SpotCheck.schedule(this)
        com.coffeelabs.monitor.guard.InstallGuard.listen(this)
        // varredura de segurança a cada Wi-Fi conectado
        com.coffeelabs.monitor.web.NetGate.init(this) // portão de internet: antes de qualquer chamada para fora
        com.coffeelabs.monitor.store.WalletStore.init(this) // Wallet (1.1.0): lista de endereços, cifrada no chip
        com.coffeelabs.monitor.store.WalletBotStore.init(this) // Wallet (1.4.0): regra e diário do bot, cifrados no chip
        com.coffeelabs.monitor.store.BotStrategyStore.init(this) // Wallet (1.7.0): bots que compram e vendem, cifrados no chip
        com.coffeelabs.monitor.store.SeedVault.init(this) // Wallet (1.2.0): frase secreta no chip, presa à digital
        // 1.14.0: escudo da Wallet. Acessibilidade ligada → confere na hora; e o Hélio confere a si mesmo ao abrir
        com.coffeelabs.monitor.guard.WalletShield.watch(this)
        // 1.21.0: a autoconferência virou o Raio-X do núcleo (app, aparelho e chip); 🚨 tranca o sensível e avisa
        Thread({ com.coffeelabs.monitor.guard.CoreCheck.run(this) }, "helio-self-check").start()
        com.coffeelabs.monitor.guard.WifiWatch.register(this)
        // câmera e microfone escondidos (tela apagada → aviso vermelho)
        runCatching { com.coffeelabs.monitor.guard.CamMicWatch.start(this) }
        // estudo semanal dos temas que você deu ao Hélio (só agenda se houver tema)
        com.coffeelabs.monitor.guard.StudyWatch.schedule(this)
        // VPN ligando (Bluetooth e USB chegam pelo manifesto)
        com.coffeelabs.monitor.guard.ConnWatch.register(this)
        // pedidos de pareamento e pareamentos novos (o Android avisa enquanto o Hélio está de pé)
        com.coffeelabs.monitor.guard.BtGuard.listen(this)
        // 1.70.0: guarda USB do chat USBc (teclado no cabo, modo do cabo, carregador, depuração e a volta da trava)
        runCatching { com.coffeelabs.monitor.guard.UsbGuard.attach(this) }
        // procura versão nova do Hélio de 6 em 6 h
        // (na versão vitrine quem avisa e atualiza é o app CoffeeLabs)
        if (!BuildConfig.VITRINE) com.coffeelabs.monitor.github.SelfUpdate.schedule(this)
        com.coffeelabs.monitor.guard.LanWatch.schedule(this)
        com.coffeelabs.monitor.guard.StatusWatch.schedule(this)
        com.coffeelabs.monitor.guard.DownloadWatch.arm(this)
        // monitor do GitHub (só se você conectou)
        if (com.coffeelabs.monitor.github.GitHubStore(this).user != null) com.coffeelabs.monitor.github.GitHubWatcher.schedule(this)
        if (com.coffeelabs.monitor.github.GitHubStore(this).hasToken) com.coffeelabs.monitor.github.VisitGuard.schedule(this)
    }

    /** O app CoffeeLabs desliga a coleta em segundo plano (o Hélio avulso é quem monitora). */
    protected open val agendarMonitor: Boolean = true

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ALERTS, "Alertas de segurança e calor", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Novos acessos sensíveis, superaquecimento e pouco espaço"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_HELIO, "Pop-ups do Hélio", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Perguntas e avisos do Hélio que aparecem no topo da tela, mesmo com o app fechado"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_GITHUB, "GitHub", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Commits, builds, releases, visitas e alertas dos seus repositórios (pop-up do Hélio)"
            }
        )
        // canal antigo do GitHub (sem pop-up) sai de cena
        runCatching { nm.deleteNotificationChannel("github") }
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_CONN, "Wi-Fi, Bluetooth e conexões", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Varredura de cada Wi-Fi, aparelhos Bluetooth novos, pareamentos, VPN e dispositivos USB"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_STATUS, "Status de segurança (a cada 30 min)", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Resumo silencioso da varredura. Se algo piorar, o aviso vem como pop-up do Hélio"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_WAKE, "Escuta do chamado \"Hélio\"", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Aviso fixo enquanto o Hélio espera ouvir o próprio nome com o app fechado (sem internet, nada é gravado)"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_MUSICA, "Música do Hélio", NotificationManager.IMPORTANCE_LOW).apply {
                description = "O que está tocando, com anterior, tocar/pausar, próxima e volume (também na tela de bloqueio). Só música: a voz não passa por aqui"
                setShowBadge(false)
                lockscreenVisibility = android.app.Notification.VISIBILITY_PUBLIC
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_HEALTH, "Atividade do aparelho", NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "Apps instalados e removidos"
            }
        )
    }

    companion object {
        const val CHANNEL_ALERTS = "alerts"
        const val CHANNEL_HEALTH = "activity"
        const val CHANNEL_STATUS = "status"
        const val CHANNEL_GITHUB = "github_helio"
        const val CHANNEL_CONN = "conexoes"
        const val CHANNEL_HELIO = "helio"
        const val CHANNEL_WAKE = "escuta"
        const val CHANNEL_MUSICA = "musica"
        private const val PERIODIC = "monitor-periodic"

        /** Coleta uma amostra e compara o estado de segurança imediatamente. */
        fun runNow(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "monitor-now",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<MonitorWorker>().build()
            )
        }
    }
}
