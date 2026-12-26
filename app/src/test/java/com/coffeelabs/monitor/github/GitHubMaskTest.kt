package com.coffeelabs.monitor.github

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class GitHubMaskTest {
    @Test fun tokenNaConversaNaoMostraNadaDoSegredo() {
        val secret = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789"
        assertEquals("ghp_••••••••", GitHubStore.mask("ghp_$secret"))
        assertEquals("github_pat_••••••••", GitHubStore.mask(" github_pat_$secret "))
        assertEquals("••••••••", GitHubStore.mask(secret))
        listOf("ghp_", "gho_", "github_pat_").forEach { p -> assertFalse(GitHubStore.mask(p + secret).any { it in secret && it !in p }) }
    }
}
