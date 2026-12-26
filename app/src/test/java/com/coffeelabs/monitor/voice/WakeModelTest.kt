package com.coffeelabs.monitor.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.File

class WakeModelTest {
    @Test fun caminhosDoPacote() {
        assertEquals("am/final.mdl", WakeModel.safeEntry("vosk-model-small-pt-0.3/am/final.mdl"))
        assertEquals("Gr.fst", WakeModel.safeEntry("vosk-model-small-pt-0.3/Gr.fst"))
        // tentar sair da pasta, caminho absoluto, outra pasta de cima, barra invertida
        assertNull(WakeModel.safeEntry("vosk-model-small-pt-0.3/../../shared_prefs/x.xml"))
        assertNull(WakeModel.safeEntry("/data/data/com.coffeelabs.monitor/x"))
        assertNull(WakeModel.safeEntry("outra-pasta/am/final.mdl"))
        assertNull(WakeModel.safeEntry("vosk-model-small-pt-0.3\\..\\x"))
        assertNull(WakeModel.safeEntry("vosk-model-small-pt-0.3/"))
        assertNull(WakeModel.safeEntry(""))
    }

    @Test fun digitalSha256() {
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", WakeModel.sha256(ByteArray(0).inputStream()))
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", WakeModel.sha256("abc".toByteArray().inputStream()))
        assertEquals(64, WakeModel.SHA256.length)
    }

    @Test fun digitalDaPastaMudaSeUmArquivoMudar() {
        val d = File.createTempFile("ouvido", "").also { it.delete(); it.mkdirs() }
        try {
            File(d, "am").mkdirs()
            File(d, "am/final.mdl").writeText("modelo")
            File(d, "Gr.fst").writeText("gramatica")
            val a = WakeModel.fingerprint(d)
            assertEquals(a, WakeModel.fingerprint(d))
            File(d, "Gr.fst").writeText("gramatica mexida")
            assertNotEquals(a, WakeModel.fingerprint(d))
        } finally { d.deleteRecursively() }
    }
}
