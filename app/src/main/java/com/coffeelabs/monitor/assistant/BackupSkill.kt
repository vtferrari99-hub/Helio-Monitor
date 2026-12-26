package com.coffeelabs.monitor.assistant

/** Backup das memórias no Google Drive visto pela conversa. */
class BackupAccess(
    val state: () -> BackupState,
    /** Envia agora, se algo mudou. Devolve a frase com o resultado. */
    val runNow: () -> String,
    /** Para de enviar e esquece a senha do backup neste celular (as cópias do Drive ficam). */
    val disconnect: () -> Unit,
)

data class BackupState(
    val connected: Boolean,
    /** A senha do backup já foi criada neste celular? */
    val hasPass: Boolean,
    /** Hora da última cópia enviada (0 = nunca). */
    val last: Long,
    val error: String?,
    /** Memórias trancadas (trava de pânico ou a seu pedido)? */
    val memLocked: Boolean,
    /** Modo offline do Hélio ligado? */
    val offline: Boolean,
    /** Conector "Backup no Drive" ligado no portão de internet? */
    val connectorOn: Boolean,
)

/**
 * "backup", "conectar drive", "fazer backup agora", "restaurar backup", "trocar senha do backup",
 * "desconectar drive", "apagar backup do drive" (este só com a digital/PIN).
 * A senha do backup nunca é digitada na conversa: sempre na tela própria (não fica guardada em chat nenhum).
 */
object BackupSkill {
    private fun has(q: String, vararg w: String) = w.any { it in q }

    fun matches(q: String): Boolean =
        has(q, "backup", "becape", "beckup", "bekup", "copia de seguranca", "copia das memorias", "copia dos chats", "google drive") ||
            (Regex("\\bdrive\\b").containsMatchIn(q) && has(q, "conect", "deslig", "ligar", "liga ", "ativ", "memoria", "chats", "salvar", "guardar", "enviar"))

    private val connect = ChatAction("Conectar Drive", ChatAction.Kind.DRIVE_CONNECT)
    private val newPass = ChatAction("Criar senha do backup", ChatAction.Kind.BACKUP_PASS)
    private val hm get() = java.text.SimpleDateFormat("dd/MM 'às' HH:mm", java.util.Locale("pt", "BR"))

    private fun lockedReply() = Reply(
        "As memórias estão trancadas, então o backup está parado: nada sai do celular e nada é trazido do Drive. Destranque com a digital ou o PIN para continuar.",
        null, listOf(ChatAction("Destrancar memórias", ChatAction.Kind.MEM_UNLOCK)),
    )

    private fun notReady(s: BackupState): Reply? = when {
        !s.connected -> Reply(
            "O backup no Drive ainda não está conectado. Ele guarda uma cópia cifrada das memórias dos chats numa pasta escondida, só do Hélio. Eu não vejo nenhum outro arquivo do seu Drive.",
            null, listOf(connect),
        )
        !s.hasPass -> Reply("Falta criar a senha do backup. É ela que fecha a cópia antes de sair do celular. Sem ela ninguém abre, nem o Google.", null, listOf(newPass))
        else -> null
    }

    fun answer(q: String, b: BackupAccess, now: Long = System.currentTimeMillis()): Reply {
        val s = b.state()
        val wipe = has(q, "apagar", "apaga ", "apague", "excluir", "exclui ", "exclua", "deletar", "limpar") && !has(q, "senha")
        val off = !wipe && has(q, "desconect", "deslig", "desativ", "parar", "pare ", "remover", "tirar")
        // ---------- apagar as cópias do Drive ----------
        if (wipe) {
            if (!s.connected) return Reply("O Drive não está conectado, então não tenho como apagar nada lá.", null, listOf(connect))
            if (s.memLocked) return lockedReply()
            // apagar a cópia de segurança é a ação mais séria daqui: só com a sua digital/PIN
            return Reply(
                "Apagar todas as cópias das memórias que estão no Drive? As memórias deste celular continuam. Isso não tem volta, e eu peço a sua digital antes.",
                null, listOf(ChatAction("Apagar do Drive", ChatAction.Kind.BACKUP_WIPE, danger = true)),
            )
        }
        // ---------- desconectar ----------
        if (off) {
            if (!s.connected) return Reply("O backup no Drive já está desligado.")
            b.disconnect()
            return Reply(
                "Backup desligado. Não envio mais nada, o conector do Drive foi desligado e esqueci a senha do backup neste celular. " +
                    "As cópias que já estão no Drive continuam lá. Para apagá-las, conecte de novo e diga \"apagar backup do drive\".",
            )
        }
        // ---------- restaurar ----------
        if (has(q, "restaur", "recuper", "de volta", "trazer", "traga", "baixar", "resgat")) {
            if (s.memLocked) return lockedReply()
            if (!s.connected) return Reply("Para restaurar, primeiro conecte o Drive onde está a cópia.", null, listOf(connect))
            return Reply(
                "Eu busco a cópia mais nova no Drive e troco os chats deste celular pelos dela. Você digita a senha do backup na próxima tela (ela não passa pela conversa).",
                null, listOf(ChatAction("Restaurar do Drive", ChatAction.Kind.BACKUP_RESTORE, danger = true)),
            )
        }
        // ---------- senha ----------
        if (has(q, "senha")) {
            if (!s.connected) return notReady(s)!!
            return Reply(
                if (s.hasPass) "Trocar a senha vale para as próximas cópias. As antigas continuam abrindo só com a senha antiga, e saem do Drive sozinhas depois de 3 cópias novas."
                else "A senha do backup fecha a cópia antes de sair do celular. Guarde bem: sem ela a cópia não abre, e eu não tenho como recuperar.",
                null, listOf(ChatAction(if (s.hasPass) "Trocar senha do backup" else "Criar senha do backup", ChatAction.Kind.BACKUP_PASS)),
            )
        }
        // ---------- conectar ----------
        if (has(q, "conect", "ligar", "liga ", "ativ", "configur") && !s.connected) return notReady(s)!!
        // ---------- enviar agora ----------
        if (has(q, "agora", "fazer", "faz ", "faca", "salvar", "salva ", "enviar", "envia ", "atualizar", "atualiza ", "mandar", "manda ")) {
            if (s.memLocked) return lockedReply()
            notReady(s)?.let { return it }
            if (s.offline) return Reply("O modo offline do Hélio está ligado, então o backup não sai. Para voltar: \"ligar internet do Hélio\".")
            if (!s.connectorOn) return Reply("O conector do Drive está desligado no portão de internet. Para voltar: \"ligar conector drive\".")
            return Reply(b.runNow())
        }
        // ---------- situação ----------
        notReady(s)?.let { return it }
        val paused = when {
            s.memLocked -> "parado (memórias trancadas)"
            s.offline -> "parado (modo offline)"
            !s.connectorOn -> "parado (conector desligado)"
            else -> "ligado"
        }
        val rows = listOf(
            "Backup no Drive" to paused,
            "Última cópia" to (if (s.last > 0) hm.format(java.util.Date(s.last)) else "nenhuma ainda"),
            "O que sobe" to "cópia cifrada",
            "Onde fica" to "pasta só do Hélio",
        ) + (s.error?.let { listOf("Último erro" to it.take(60)) } ?: emptyList())
        return Reply(
            "O backup guarda no Drive uma cópia cifrada das memórias dos chats. Envio sozinho quando algo muda e deixo as 3 últimas cópias. " +
                "A memória continua valendo aqui no celular: o Drive é só a cópia de segurança.",
            ChatCard("Backup das memórias", rows, if (s.error != null || paused != "ligado") Tone.NEUTRAL else Tone.GOOD),
            listOf(
                ChatAction("Fazer backup agora", ChatAction.Kind.ASK, query = "fazer backup agora"),
                ChatAction("Restaurar", ChatAction.Kind.ASK, query = "restaurar backup"),
                ChatAction("Desligar backup", ChatAction.Kind.ASK, query = "desligar backup do drive"),
            ),
        )
    }
}
