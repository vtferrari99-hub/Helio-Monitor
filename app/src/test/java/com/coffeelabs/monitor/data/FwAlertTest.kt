package com.coffeelabs.monitor.data

import com.coffeelabs.monitor.data.FwAlert.Kind
import com.coffeelabs.monitor.data.TrustLogic.Level
import com.coffeelabs.monitor.data.TrustLogic.Now
import com.coffeelabs.monitor.data.TrustLogic.Spot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.86.0: avisos do firewall só no chat Firewall; na barra, só risco de invasão. */
class FwAlertTest {
    @Test fun rotinaNaoVaiParaABarra() {
        listOf(
            Kind.BARROU_APP, Kind.BLOQUEIO_GERAL, Kind.SEGUNDO_PLANO, Kind.PROTEGIDO_BARRADO, Kind.WIFI_ESTRANHO,
            Kind.DNS_DESLIGADO, Kind.GASTO_ESCONDIDO, Kind.RAIO_X, Kind.MADRUGADA_CALMA,
        ).forEach { assertFalse("$it não é risco de invasão", FwAlert.bar(it)) }
    }

    @Test fun riscoDeInvasaoVaiParaABarra() {
        listOf(Kind.WIFI_CLONE, Kind.DNS_IMPEDIDO, Kind.VPN_TOMADA, Kind.PORTAO_CAIU, Kind.MADRUGADA_RISCO)
            .forEach { assertTrue("$it é risco", FwAlert.bar(it)) }
    }

    @Test fun wifiCloneERiscoWifiForaDaListaNao() {
        val casa = Spot("Casa", setOf("aa:bb:cc:dd:ee:ff"), 2)
        fun kind(n: Now) = FwAlert.wifi(TrustLogic.judge(n, listOf(casa)))
        // mesmo nome, outro ponto de acesso
        assertEquals(Kind.WIFI_CLONE, kind(Now(TrustLogic.Kind.WIFI, "Casa", "11:22:33:44:55:66", 2)))
        // mesmo nome e ponto, senha mais fraca
        assertEquals(Kind.WIFI_CLONE, kind(Now(TrustLogic.Kind.WIFI, "Casa", "aa:bb:cc:dd:ee:ff", 0)))
        // Wi-Fi do shopping: só fora da lista
        assertEquals(Kind.WIFI_ESTRANHO, kind(Now(TrustLogic.Kind.WIFI, "Shopping", "11:22:33:44:55:66", 2)))
        // nome ilegível (sem localização): não sabe, não acusa clone
        assertEquals(Kind.WIFI_ESTRANHO, kind(Now(TrustLogic.Kind.WIFI, null, null, 2)))
        // o de casa continua confiável e sem marca de clone
        val ok = TrustLogic.judge(Now(TrustLogic.Kind.WIFI, "Casa", "aa:bb:cc:dd:ee:ff", 2), listOf(casa))
        assertEquals(Level.CONFIAVEL, ok.level)
        assertFalse(ok.clone)
    }

    @Test fun madrugadaSoERiscoComCameraOuPortaNova() {
        assertEquals(Kind.MADRUGADA_CALMA, FwAlert.madrugada(0, 0))
        assertEquals(Kind.MADRUGADA_RISCO, FwAlert.madrugada(1, 0))
        assertEquals(Kind.MADRUGADA_RISCO, FwAlert.madrugada(0, 2))
    }
}
