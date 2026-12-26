package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.brain.ApkLink
import com.coffeelabs.monitor.brain.DeepLogic

/** O que o download de APK precisa: o conector, o modo offline e como ligar o conector. */
class ApkFetchAccess(val enabled: () -> Boolean, val offline: () -> Boolean, val enable: () -> Unit)

/**
 * "baixar apk https://…", ou só o link de um .apk: o Hélio baixa o arquivo para a pasta privada dele
 * (sem instalar), analisa e diz se é seguro. Sempre pede a sua confirmação antes de ir à internet.
 */
object ApkFetchSkill {
    private val confirmRx = Regex("(?i)^\\s*confirmar baixar apk\\s+(\\S+)\\s*$")

    fun matches(raw: String): Boolean = confirmRx.matches(raw) || ApkLink.wants(raw)

    fun answer(raw: String, a: ApkFetchAccess): Reply {
        val confirmed = confirmRx.find(raw)
        val url = confirmed?.groupValues?.get(1) ?: ApkLink.urlIn(raw) ?: return ApkSkill.ask()
        ApkLink.refuse(url)?.let { return Reply("Não baixo esse arquivo: $it.") }
        val host = DeepLogic.site(url)
        val name = ApkLink.fileName(url)
        if (a.offline()) return Reply("O modo offline do Hélio está ligado, então não baixo nada. Para voltar: \"ligar internet do Hélio\".")
        // 1.20.1: o conector "Baixar APK" só liga com a digital, na aba APIs
        if (!a.enabled()) return Reply(
            "Para baixar esse APK ($name, de $host) eu preciso do conector \"Baixar APK\" ligado, e ligar é com a sua digital. " +
                "Abri as APIs: ligue \"Baixar APK\" e me mande o link de novo. Eu só baixo e analiso, não instalo.",
            apis = true,
        )
        if (confirmed == null) return Reply(
            "Posso baixar esse APK só para analisar. Ele fica guardado dentro do Hélio e NÃO é instalado.\n" +
                "• Arquivo: $name\n• Site: $host\n" +
                "O site vê o endereço de internet do celular, como num navegador. Limite: ${ApkLink.mb(ApkLink.MAX_BYTES)}.",
            null, listOf(ChatAction("Baixar e analisar", ChatAction.Kind.ASK, query = "confirmar baixar apk $url")),
        )
        return Reply("Baixando $name de $host… Não instalo nada: só baixo e analiso. Já te falo.", fetchApk = url)
    }
}
