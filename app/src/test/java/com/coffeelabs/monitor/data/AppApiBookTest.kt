package com.coffeelabs.monitor.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AppApiBookTest {
    @Test fun guardaSemRepetirEAMaisNovaNoTopo() {
        var l = emptyList<AppApiBook.Entry>()
        l = AppApiBook.add(l, AppApiBook.Entry("com.spotify.music", "Spotify", "Tocar por busca", 1))
        l = AppApiBook.add(l, AppApiBook.Entry("com.spotify.music", "Spotify", "Link próprio: spotify:", 2))
        l = AppApiBook.add(l, AppApiBook.Entry("com.spotify.music", "Spotify", "Tocar por busca", 3))
        assertEquals(listOf("Tocar por busca", "Link próprio: spotify:"), l.map { it.door })
        assertEquals(3L, l[0].time)
        // pacote inválido não entra
        assertEquals(l, AppApiBook.add(l, AppApiBook.Entry("../x", "X", "Y", 4)))
        assertEquals(l, AppApiBook.decode(AppApiBook.encode(l)))
        assertEquals(1, AppApiBook.remove(l, "com.spotify.music|Tocar por busca").size)
        assertEquals("Spo tify", AppApiBook.add(emptyList(), AppApiBook.Entry("a.b", "Spo\ttify", "D", 1))[0].label)
    }
}
