package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApiScanLogicTest {

    /** Um .dex de mentira: cabeçalho, tabela de textos e os textos (o que o Hélio lê de um app de verdade). */
    private fun dex(vararg strings: String): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val header = ByteArray(0x70)
        "dex\n035\u0000".toByteArray(Charsets.ISO_8859_1).copyInto(header)
        fun put(b: ByteArray, o: Int, v: Int) { b[o] = v.toByte(); b[o + 1] = (v shr 8).toByte(); b[o + 2] = (v shr 16).toByte(); b[o + 3] = (v shr 24).toByte() }
        put(header, 0x38, strings.size)
        put(header, 0x3C, 0x70)
        val ids = ByteArray(strings.size * 4)
        val data = java.io.ByteArrayOutputStream()
        var at = 0x70 + ids.size
        strings.forEachIndexed { i, s ->
            put(ids, i * 4, at)
            val bytes = s.toByteArray(Charsets.ISO_8859_1)
            data.write(bytes.size and 0x7F) // tamanho (uleb128 de 1 byte: textos curtos)
            data.write(bytes)
            data.write(0)
            at += bytes.size + 2
        }
        out.write(header); out.write(ids); out.write(data.toByteArray())
        return out.toByteArray()
    }

    @Test fun leTextosDoDex() {
        val got = mutableListOf<String>()
        assertEquals(3, ApiScanLogic.dexStrings(dex("Lcom/x/A;", "https://api.x.com/v1", "oi")) { got += it })
        assertEquals(listOf("Lcom/x/A;", "https://api.x.com/v1", "oi"), got)
        assertEquals(0, ApiScanLogic.dexStrings("nao e dex".toByteArray()) { })
    }

    @Test fun achaKitsEServidores() {
        val r = ApiScanLogic.scan(sequenceOf(
            dex(
                "Lcom/appsflyer/AppsFlyerLib;", "Lcom/google/android/gms/ads/AdView;", "Lcom/google/firebase/crashlytics/FirebaseCrashlytics;",
                "Lcom/google/firebase/FirebaseApp;", "Lcom/facebook/GraphRequest;", "Lcom/android/billingclient/api/BillingClient;",
                "https://graph.instagram.com/v1", "https://graph.instagram.com/me", "https://i.instagram.com/api", "http://schemas.android.com/apk/res/android",
                "https://www.w3.org/2000/svg",
            ),
        ))
        val names = r.sdks.map { it.name }
        assertTrue(names.containsAll(listOf("AppsFlyer", "Google AdMob", "Crashlytics", "Meta (Facebook SDK)", "Google Play Billing")))
        // o geral do Firebase some porque o Crashlytics (mesma família) apareceu
        assertFalse("Firebase (Google)" in names)
        assertEquals(listOf("graph.instagram.com", "i.instagram.com"), r.hosts)
        assertFalse(r.partial)
        val kinds = ApiScanLogic.byKind(r.sdks).map { it.first }
        assertEquals(ApiScanLogic.ADS, kinds.first())
        assertTrue(ApiScanLogic.scan(emptySequence()).partial)
    }

    @Test fun deQuemEOEndereco() {
        assertEquals("Meta", ApiScanLogic.owner("graph.instagram.com"))
        assertEquals("Meta", ApiScanLogic.owner("157.240.12.35"))
        assertEquals("Google", ApiScanLogic.owner("mtalk.google.com"))
        assertEquals("Google Cloud", ApiScanLogic.owner("34.120.5.1"))
        assertEquals("Google (anúncios)", ApiScanLogic.owner("ad.doubleclick.net"))
        assertNull(ApiScanLogic.owner("185.12.3.4"))
        assertNull(ApiScanLogic.owner("172.20.1.1"))
    }
}
