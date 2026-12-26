package com.coffeelabs.monitor.assistant

import com.coffeelabs.monitor.data.ApkScanner
import com.coffeelabs.monitor.data.DexXray
import com.coffeelabs.monitor.data.DexXray.Finding
import com.coffeelabs.monitor.data.DexXray.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** 1.28.0: o cartão "Raio-X do APK" com o que o código faz por dentro. */
class ApkXrayReportTest {
    private fun report(x: DexXray.Result?, v: ApkScanner.Verdict) =
        ApkScanner.Report(File("x.apk"), "Banco Falso", "com.banco.falso", "1.0", 1, 2_000_000, "ab".repeat(32), null, null, false, 34, emptyList(), v, x)

    @Test fun golpeAparecePorDentro() {
        val x = DexXray.judge(emptyList(), emptyList(), emptyList()).copy(
            findings = listOf(Finding("sms_send", Level.HIGH, "Manda SMS pelo código"), Finding("a11y_act", Level.HIGH, "Age sozinho pela acessibilidade"), Finding("apps", Level.INFO, "Lista os apps instalados")),
            alarm = true,
        )
        val r = ApkSkill.report(report(x, ApkScanner.Verdict.DANGER))
        assertTrue(r.text, "golpe bancário" in r.text && "manda SMS pelo código" in r.text)
        val card = r.card!!
        assertTrue(card.rows.any { it.first == "🚨 Por dentro" })
        assertTrue(card.rows.any { it.first == "🚨 Manda SMS pelo código" })
        assertTrue(card.limit > 0)
        assertEquals("Instalar mesmo assim", r.actions.single().label)
    }

    @Test fun semRaioXPorDentroOCartaoFicaComoAntes() {
        val r = ApkSkill.report(report(null, ApkScanner.Verdict.SAFE))
        assertEquals(0, r.card!!.limit)
        assertFalse(r.card!!.rows.any { it.first.startsWith("Por dentro") })
        assertFalse("golpe bancário" in r.text)
    }
}
