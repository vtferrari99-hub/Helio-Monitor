package com.coffeelabs.monitor.web

import com.coffeelabs.monitor.brain.OwnerRules
import org.json.JSONObject

/** Duas perguntas ao Google: "de quem é esta conta?" (login) e "de quem é este Drive?" (backup). Lógica pura. */
object GoogleAccount {
    const val USERINFO = "https://www.googleapis.com/oauth2/v3/userinfo"
    const val DRIVE_ABOUT = "https://www.googleapis.com/drive/v3/about?fields=user%28emailAddress%29"
    /** Permissões do login: só "quem é" e o e-mail. Nada de contatos, agenda, fotos ou arquivos. */
    val LOGIN_SCOPES = listOf("openid", "email")

    private fun fail(what: String, code: Int): Nothing = throw DriveClient.DriveError(
        code,
        when (code) {
            401 -> "a autorização do Google venceu ou foi retirada"
            403 -> "o Google recusou o acesso"
            429 -> "muitas chamadas seguidas; tente daqui a pouco"
            in 500..599 -> "o Google está fora do ar agora ($code)"
            else -> "não consegui $what ($code)"
        },
    )

    fun userInfo(http: DriveClient.Http): OwnerRules.Identity {
        val r = http.call("GET", USERINFO, null, null)
        if (r.code != 200) fail("confirmar a conta", r.code)
        return OwnerRules.parseUserInfo(String(r.body, Charsets.UTF_8)) ?: throw DriveClient.DriveError(200, "o Google não disse de quem é a conta")
    }

    /** E-mail da conta dona do Drive conectado (null se o Drive não disser). */
    fun driveEmail(http: DriveClient.Http): String? {
        val r = http.call("GET", DRIVE_ABOUT, null, null)
        if (r.code != 200) fail("conferir a conta do Drive", r.code)
        return runCatching { JSONObject(String(r.body, Charsets.UTF_8)).getJSONObject("user").optString("emailAddress").trim().lowercase() }.getOrNull()?.takeIf { it.isNotBlank() }
    }
}
