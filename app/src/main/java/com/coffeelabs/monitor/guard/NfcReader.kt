package com.coffeelabs.monitor.guard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.coffeelabs.monitor.data.NfcLogic
import com.coffeelabs.monitor.data.NfcRecord
import com.coffeelabs.monitor.data.NfcTag

/**
 * Leitor NFC do Hélio. Enquanto ele espera uma tag (30 s, com o Hélio na tela), o Android entrega a tag só para o Hélio:
 * nenhum link abre, nenhum app é chamado. O Hélio lê o conteúdo e conta o que a tag faria, sem executar nada.
 * De cartões (banco, transporte, documento) ele só diz o tipo: não lê nada de dentro.
 */
object NfcReader {
    const val WAIT_MS = 30_000L
    private const val FLAGS = NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V

    private val main = Handler(Looper.getMainLooper())
    private var timeout: Runnable? = null

    /** null = o celular não tem NFC; false = está desligado; true = pronto. */
    fun state(ctx: Context): Boolean? = runCatching { NfcAdapter.getDefaultAdapter(ctx)?.isEnabled }.getOrNull()

    /** Espera uma tag e devolve o que tem nela. [onFail] recebe o motivo em palavras. */
    fun read(activity: Activity, onTag: (NfcTag) -> Unit, onFail: (String) -> Unit) =
        listen(activity, onFail) { tag -> runCatching { onTag(readTag(tag)) }.onFailure { onFail("não consegui ler a tag (${it.message ?: "afastou cedo demais?"})") } }

    /** Espera uma tag e grava [records] nela (apaga o que havia). */
    fun write(activity: Activity, records: List<NfcRecord>, onDone: () -> Unit, onFail: (String) -> Unit) =
        listen(activity, onFail) { tag -> runCatching { writeTag(tag, records) }.fold({ why -> if (why == null) onDone() else onFail(why) }, { onFail("a gravação falhou (${it.message ?: "afastou cedo demais?"})") }) }

    fun cancel(activity: Activity) {
        timeout?.let { main.removeCallbacks(it) }
        timeout = null
        runCatching { NfcAdapter.getDefaultAdapter(activity)?.disableReaderMode(activity) }
    }

    private fun listen(activity: Activity, onFail: (String) -> Unit, onTag: (Tag) -> Unit) {
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(activity) }.getOrNull()
        if (adapter == null) { onFail("este celular não tem NFC"); return }
        if (!adapter.isEnabled) { onFail("o NFC está desligado"); return }
        cancel(activity)
        val give = Runnable { cancel(activity); onFail("ninguém encostou uma tag em 30 segundos") }
        timeout = give
        main.postDelayed(give, WAIT_MS)
        runCatching {
            adapter.enableReaderMode(activity, { tag ->
                // uma tag por pedido: fecha o leitor e lê (aqui já estamos fora da tela)
                main.post { cancel(activity) }
                onTag(tag)
            }, FLAGS, null)
        }.onFailure { cancel(activity); onFail("o Android não deixou abrir o leitor agora") }
    }

    private fun readTag(tag: Tag): NfcTag {
        val techs = tag.techList.orEmpty().toList()
        val uid = (tag.id ?: ByteArray(0)).joinToString("") { "%02X".format(it) }
        val ndef = Ndef.get(tag) ?: return NfcTag(uid, techs, emptyList())
        try {
            ndef.connect()
            val msg = runCatching { ndef.ndefMessage }.getOrNull() ?: ndef.cachedNdefMessage
            val records = msg?.records.orEmpty().map { NfcRecord(it.tnf.toInt(), it.type ?: ByteArray(0), it.payload ?: ByteArray(0)) }
            return NfcTag(uid, techs, NfcLogic.read(records), ndef.isWritable, ndef.maxSize, msg?.byteArrayLength ?: 0)
        } finally {
            runCatching { ndef.close() }
        }
    }

    /** Devolve null se gravou; senão, o motivo. */
    private fun writeTag(tag: Tag, records: List<NfcRecord>): String? {
        val msg = NdefMessage(records.map { NdefRecord(it.tnf.toShort(), it.type, ByteArray(0), it.payload) }.toTypedArray())
        Ndef.get(tag)?.let { n ->
            try {
                n.connect()
                if (!n.isWritable) return "essa tag está protegida contra gravação"
                if (n.maxSize < msg.byteArrayLength) return "essa tag é pequena demais (cabe ${n.maxSize} bytes; preciso de ${msg.byteArrayLength})"
                n.writeNdefMessage(msg)
                return null
            } finally {
                runCatching { n.close() }
            }
        }
        NdefFormatable.get(tag)?.let { f ->
            try {
                f.connect()
                f.format(msg)
                return null
            } finally {
                runCatching { f.close() }
            }
        }
        return "essa tag não aceita gravação (cartões de banco e transporte não aceitam)"
    }

    /** O celular foi encostado numa tag do Hélio com o app fechado: qual pergunta fixa ela dispara (null = nenhuma). */
    fun commandFrom(intent: Intent?): String? {
        if (intent?.action != NfcAdapter.ACTION_NDEF_DISCOVERED) return null
        val raw = runCatching {
            if (Build.VERSION.SDK_INT >= 33) intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES, NdefMessage::class.java)?.toList()
            else @Suppress("DEPRECATION") intent.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)?.filterIsInstance<NdefMessage>()
        }.getOrNull().orEmpty()
        val records = raw.flatMap { m -> m.records.orEmpty().map { NfcRecord(it.tnf.toInt(), it.type ?: ByteArray(0), it.payload ?: ByteArray(0)) } }
        return NfcLogic.helioCommand(records)
    }
}
