package com.coffeelabs.monitor.brain

import android.content.Context
import com.coffeelabs.monitor.web.GoogleAccount
import com.coffeelabs.monitor.web.NetGate
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit

/**
 * Login do dono com a conta Google (as regras estão em OwnerRules; aqui é só a parte do Android).
 *
 *  - pede ao Google apenas "openid" e "email": o Hélio fica sabendo de quem é a conta e mais nada;
 *  - quem confirma a conta é o próprio Google, numa chamada pelo portão de internet (conector "Login do Google");
 *  - guarda só o e-mail e um resumo (hash) do número da conta. Nenhuma senha e nenhum token ficam no Hélio;
 *  - a digital/PIN continua sendo a chave do dia a dia e funciona sem internet. O login diz de quem é o Hélio.
 */
object GoogleLogin {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("helio_owner", Context.MODE_PRIVATE)

    fun request(): AuthorizationRequest =
        AuthorizationRequest.builder().setRequestedScopes(GoogleAccount.LOGIN_SCOPES.map { Scope(it) }).build()

    fun owner(ctx: Context): OwnerRules.Owner? {
        val p = prefs(ctx)
        val hash = p.getString("sub", null) ?: return null
        val email = p.getString("email", null) ?: return null
        return OwnerRules.Owner(hash, email, p.getLong("since", 0L))
    }

    fun lastOk(ctx: Context): Long = prefs(ctx).getLong("ok", 0L)

    // ---------- convite do primeiro acesso e lembrete (guardado à parte: sair da conta não apaga a sua escolha) ----------
    private fun nudgePrefs(ctx: Context) = ctx.getSharedPreferences("helio_login_aviso", Context.MODE_PRIVATE)
    fun remindMuted(ctx: Context): Boolean = nudgePrefs(ctx).getBoolean("mudo", false)
    fun setRemindMuted(ctx: Context, muted: Boolean) { nudgePrefs(ctx).edit().putBoolean("mudo", muted).apply() }

    /** Deve convidar agora? Já anota que convidou, para não repetir a cada abertura. */
    fun nudgeNow(ctx: Context, now: Long = System.currentTimeMillis()): OwnerRules.Nudge? {
        NetGate.init(ctx)
        val p = nudgePrefs(ctx)
        val n = OwnerRules.nudge(owner(ctx) != null, p.getBoolean("primeiro", false), p.getLong("ultimo", 0L), remindMuted(ctx), NetGate.offline(), now) ?: return null
        p.edit().putBoolean("primeiro", true).putLong("ultimo", now).apply()
        return n
    }

    /** Tira o dono deste celular (quem chama já confirmou com a digital/PIN). */
    fun forget(ctx: Context) {
        prefs(ctx).edit().clear().commit()
        NetGate.init(ctx)
        NetGate.setEnabled(NetGate.Conn.GOOGLE, false)
    }

    class Outcome(val text: String, val ok: Boolean)

    /**
     * Depois da tela do Google: pergunta ao Google de quem é a conta e aplica as regras do dono.
     * Chame fora da tela (fala com a internet).
     */
    @Synchronized fun signIn(ctx: Context, now: Long = System.currentTimeMillis()): Outcome {
        NetGate.init(ctx)
        if (NetGate.offline()) return Outcome("O modo offline do Hélio está ligado, e o login precisa falar com o Google. Diga \"ligar internet do Hélio\" e tente de novo.", false)
        // você tocou em Entrar: liga o conector do login (ele nasce desligado)
        NetGate.setEnabled(NetGate.Conn.GOOGLE, true)
        return try {
            val r = Tasks.await(Identity.getAuthorizationClient(ctx.applicationContext).authorize(request()), 25, TimeUnit.SECONDS)
            val token = (if (r.hasResolution()) null else r.accessToken) ?: return Outcome("O Google pediu para confirmar o acesso de novo. Toque em Entrar outra vez.", false)
            val id = GoogleAccount.userInfo(DriveBackup.http(NetGate.Conn.GOOGLE, token))
            when (val v = OwnerRules.judge(owner(ctx), id, now)) {
                is OwnerRules.Verdict.First -> {
                    prefs(ctx).edit().putString("sub", v.owner.subHash).putString("email", v.owner.email).putLong("since", now).putLong("ok", now).commit()
                    Outcome("Pronto. ✓ Este Hélio agora é de ${OwnerRules.mask(v.owner.email)}. Outra conta não entra aqui, e o backup só conecta nessa conta. A digital continua sendo a chave do dia a dia.", true)
                }
                is OwnerRules.Verdict.Same -> {
                    prefs(ctx).edit().putLong("ok", now).apply()
                    Outcome("Confirmado: é você. ✓", true)
                }
                is OwnerRules.Verdict.Other ->
                    Outcome("Essa não é a conta do dono. Este Hélio é de ${v.ownerMasked} e continua sendo. Nada mudou.", false)
                is OwnerRules.Verdict.Unverified ->
                    Outcome("O Google não confirmou o e-mail dessa conta, então ela não serve para ser a dona do Hélio. Nada mudou.", false)
            }
        } catch (e: Exception) {
            Outcome("Não consegui concluir o login: ${DriveBackup.explain(e)}. Nada mudou.", false)
        }
    }
}
