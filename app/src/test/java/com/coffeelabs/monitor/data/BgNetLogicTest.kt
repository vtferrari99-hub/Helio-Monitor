package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BgNetLogicTest {
    private val mb = BgNetLogic.MB
    private fun app(pkg: String, hour: Long, system: Boolean = false, today: Long = hour) = BgNetLogic.App(pkg, pkg.uppercase(), system, hour, today)

    /** Três dias observados: o Instagram gasta ~6 MB por dia fora da tela; o TikTok nunca gastou. */
    private fun learned(): BgDays {
        var d: BgDays = emptyMap()
        d = BgNetLogic.update(d, 20261120, mapOf("ig" to 6 * mb))
        d = BgNetLogic.update(d, 20261121, mapOf("ig" to 6 * mb))
        d = BgNetLogic.update(d, 20261122, mapOf("ig" to 6 * mb))
        return d
    }

    @Test fun limiteDaHora() {
        val f = BgNetLogic.check(listOf(app("ig", 72 * mb), app("tt", 20 * mb), app("gms", 72 * mb, system = true)), emptyMap(), 20261123, emptySet(), emptyMap(), 0)
        assertEquals(listOf("ig" to BgNetLogic.Why.HOUR), f.map { it.app.pkg to it.why }) // sistema só a partir de 150 MB; sem histórico, nada de "normal"
        assertTrue(BgNetLogic.text(f[0], night = true).startsWith("IG gastou 72 MB de internet em segundo plano na última hora. E foi de madrugada."))
    }

    @Test fun foraDoNormalEAppNovo() {
        val d = learned()
        assertEquals(3, BgNetLogic.learned(d, 20261123))
        assertEquals(6 * mb, BgNetLogic.normalDay(d, "ig", 20261123))
        assertEquals(0L, BgNetLogic.normalDay(d, "tt", 20261123))
        val f = BgNetLogic.check(listOf(app("ig", 12 * mb), app("tt", 2 * mb), app("zz", 512 * 1024)), d, 20261123, emptySet(), emptyMap(), 0)
        assertEquals(listOf("ig" to BgNetLogic.Why.ABOVE, "tt" to BgNetLogic.Why.NEW), f.map { it.app.pkg to it.why })
        // dentro do normal (abaixo de 10 MB e do dia inteiro): nada
        assertTrue(BgNetLogic.check(listOf(app("ig", 5 * mb)), d, 20261123, emptySet(), emptyMap(), 0).isEmpty())
    }

    @Test fun ignoradoEIntervalo() {
        val apps = listOf(app("ig", 80 * mb))
        assertTrue(BgNetLogic.check(apps, emptyMap(), 20261123, setOf("ig"), emptyMap(), 0).isEmpty())
        assertTrue(BgNetLogic.check(apps, emptyMap(), 20261123, emptySet(), mapOf("ig" to 0L), 3600_000L).isEmpty())
        assertEquals(1, BgNetLogic.check(apps, emptyMap(), 20261123, emptySet(), mapOf("ig" to 0L), BgNetLogic.COOLDOWN_MS).size)
    }

    @Test fun guardaSoOitoDias() {
        var d: BgDays = emptyMap()
        for (day in 20261101..20261112) d = BgNetLogic.update(d, day, mapOf("ig" to mb))
        assertEquals(8, d["ig"]!!.size)
        assertEquals(d, BgNetLogic.decode(BgNetLogic.encode(d)))
        assertEquals("72 MB", BgNetLogic.size(72 * mb))
        assertEquals("1,5 GB", BgNetLogic.size(1536 * mb))
    }
}
