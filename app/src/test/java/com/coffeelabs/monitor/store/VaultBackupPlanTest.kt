package com.coffeelabs.monitor.store

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VaultBackupPlanTest {
    private val a = "a".repeat(32)
    private val b = "b".repeat(32)
    private val c = "c".repeat(32)
    private val P = VaultBackupPlan

    private fun index(): VaultIndex {
        var v = VaultIndex()
        v = v.added(VaultIndex.PHOTOS, "foto.jpg", "image/jpeg", 500, 1, a, "", true).first
        v = v.added(VaultIndex.DOCS, "rg.pdf", "application/pdf", 100, 2, b, "", false).first
        return v
    }
    private fun r(name: String, created: String = "2026-11-23T10:00:00Z", id: String = name + created) = VaultBackupPlan.Remote(id, name, created, 1)

    @Test fun primeiraVezSobeTudoComChaveEIndice() {
        val p = P.plan(index(), emptyList(), keyChanged = false, indexChanged = false)
        // o menor primeiro
        assertEquals(listOf(P.blobName(b), P.blobName(a), P.thumbName(a)), p.upload.map { it.remote })
        assertTrue(p.needKey)
        assertTrue(p.needIndex)
    }

    @Test fun emDiaNaoSobeNada() {
        val remote = listOf(r(P.KEY), r(P.INDEX), r(P.blobName(a)), r(P.thumbName(a)), r(P.blobName(b)))
        val p = P.plan(index(), remote, keyChanged = false, indexChanged = false)
        assertTrue(p.upload.isEmpty())
        assertFalse(p.needKey)
        assertFalse(p.needIndex)
        // senha nova: só a chave sobe de novo
        assertTrue(P.plan(index(), remote, keyChanged = true, indexChanged = false).needKey)
    }

    @Test fun limpaSoOQueSobrouENuncaOQueNaoEDoCofre() {
        val remote = listOf(
            r(P.KEY, "2026-11-20T00:00:00Z"), r(P.KEY, "2026-11-23T00:00:00Z"),
            r(P.INDEX, "2026-11-20T00:00:00Z"), r(P.INDEX, "2026-11-23T00:00:00Z"),
            r(P.blobName(a)), r(P.thumbName(a)), r(P.blobName(b)),
            r(P.blobName(c)), // apagado das gavetas
            r(P.blobName(b), "2026-11-21T00:00:00Z"), // cópia repetida
            r("helio-chats-1.bak"), r("helio-cofre-b-../../x"),
        )
        val gone = P.leftovers(index(), remote).map { it.name to it.created }.toSet()
        assertEquals(
            setOf(P.KEY to "2026-11-20T00:00:00Z", P.INDEX to "2026-11-20T00:00:00Z", P.blobName(c) to "2026-11-23T10:00:00Z", P.blobName(b) to "2026-11-21T00:00:00Z"),
            gone,
        )
    }

    @Test fun restaurarPegaOMaisNovo() {
        val remote = listOf(r(P.KEY, "2026-11-20T00:00:00Z", "k1"), r(P.KEY, "2026-11-23T00:00:00Z", "k2"), r(P.INDEX, id = "i1"), r(P.blobName(a), id = "x1"))
        val rs = P.restore(remote)
        assertEquals("k2", rs.key?.id)
        assertEquals("i1", rs.index?.id)
        assertEquals("x1", rs.blob(a)?.id)
        assertNull(rs.blob(b))
        assertNull(P.restore(emptyList()).key)
    }

    @Test fun envioEmPartesContinuaDeOndeParou() {
        assertEquals(0L, P.nextOffset(null))
        assertEquals(1048576L, P.nextOffset("bytes=0-1048575"))
        assertEquals(0L, P.nextOffset("lixo"))
        assertEquals("bytes 0-99/300", P.contentRange(0, 100, 300))
        assertEquals("bytes 200-299/300", P.contentRange(200, 100, 300))
        assertEquals("bytes */300", P.contentRange(0, 0, 300))
        assertEquals(0L, P.CHUNK % (256 * 1024))
    }
}
