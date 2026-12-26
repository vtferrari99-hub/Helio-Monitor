package com.coffeelabs.monitor.optimize

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.exp

class RoutineJudgeTest {
    private val t0 = 1_800_000_000_000L
    private val q = 15 * 60_000L

    /** Rotina de mentira: acordado das 8h às 23h, madrugada com pouca internet (com sincronizações ocasionais). */
    private fun life(days: Int, seed: Long, into: RoutineBook = RoutineBook(), start: Long = t0, alerts: MutableList<RoutineOdd>? = null): RoutineBook {
        val r = Random(seed)
        var b = into
        for (i in 0 until days * 96) {
            val ts = start + i * q
            val hour = (i % 96) / 4
            val weekend = (i / 96) % 7 >= 5
            val awake = hour in 8..22 && r.nextDouble() < 0.7
            // tela apagada: ~1 MB típico, espalhado; 1 em 40 leituras é uma sincronização de 10 a 30 MB
            val mb = if (r.nextDouble() < 0.025) 10 + r.nextDouble() * 20 else exp(r.nextGaussian() * 0.8)
            val s = RoutineSample(ts, hour, weekend, awake, if (awake) 5 + r.nextDouble() * 60 else mb, 15)
            val odd = b.judge(s)
            if (odd != null) alerts?.add(odd)
            b = b.recorded(s, odd)
        }
        return b
    }

    @Test fun aprendePrimeiroEDepoisAchaOEstranho() {
        var b = life(6, 1)
        val night = RoutineSample(t0 + 6 * 96 * q + 3 * 4 * q, 3, false, false, 300.0, 15)
        assertNull(b.judge(night))                                   // menos de 7 dias: ainda aprendendo
        b = life(15, 2, b, t0 + 6 * 96 * q)
        val odd = b.judge(night.copy(ts = t0 + 22 * 96 * q))!!
        assertEquals("trafego", odd.kind)
        assertEquals(300.0, odd.mb, 0.01)
        assertTrue("normal ${odd.usualMb}", odd.usualMb < 5)
        // tráfego pequeno ou tela ligada baixando muito: normal
        assertNull(b.judge(night.copy(ts = t0 + 22 * 96 * q, mb = 20.0)))
        assertNull(b.judge(RoutineSample(t0 + 22 * 96 * q, 15, false, true, 800.0, 15)))
        // intervalo estranho (celular ficou desligado) não conta como tráfego
        assertNull(b.judge(night.copy(ts = t0 + 22 * 96 * q, minutes = 300)))
        // em uso às 4h, quando nunca é usado
        assertEquals("uso", b.judge(RoutineSample(t0 + 22 * 96 * q, 4, false, true, 1.0, 15))!!.kind)
        assertNull(b.judge(RoutineSample(t0 + 22 * 96 * q, 14, false, true, 1.0, 15)))
    }

    @Test fun poucoAlarmeFalsoNaVidaNormal() {
        var total = 0
        for (seed in 1L..20L) {
            val alerts = mutableListOf<RoutineOdd>()
            life(60, seed, alerts = alerts)
            total += alerts.count { it.kind == "trafego" }
        }
        // 20 celulares × 60 dias de vida normal: no máximo 1 aviso de tráfego a cada 10 celulares
        assertTrue("avisos falsos: $total", total <= 2)
    }

    @Test fun pegaVazamentoNaMaioriaDasVezes() {
        var hit = 0
        for (seed in 1L..40L) {
            val b = life(21, seed)
            val r = Random(seed)
            val s = RoutineSample(t0 + 30 * 96 * q, r.nextInt(6), seed % 7 >= 5, false, 150 + r.nextDouble() * 400, 15)
            if (b.judge(s)?.kind == "trafego") hit++
        }
        assertTrue("pegou $hit de 40", hit >= 38)
    }

    @Test fun resumoGravaELe() {
        val b = life(14, 3).recorded(RoutineSample(t0, 3, false, false, 300.0, 15), RoutineOdd(t0, "trafego", 3, 300.0, 1.2))
        assertEquals("8h–23h", RoutineBook.ranges(b.activeHours(false)))
        assertEquals("ainda não sei", RoutineBook.ranges(emptyList()))
        assertEquals("3h, 8h–10h, 22h", RoutineBook.ranges(listOf(3, 8, 9, 22)))
        assertNotNull(b.usualMb(3, false))
        assertEquals(14, b.days(t0 + 14 * RoutineBook.DAY_MS))
        val back = RoutineBook.fromJson(b.toJson())
        assertEquals(b.buckets.map { it.n }, back.buckets.map { it.n })
        assertEquals(b.odd, back.odd)
        assertEquals(b.first, back.first)
        assertEquals(RoutineBook(), RoutineBook.fromJson("lixo"))
    }
}
