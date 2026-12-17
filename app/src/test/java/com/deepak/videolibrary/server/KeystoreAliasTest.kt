package com.deepak.videolibrary.server

import org.junit.Assert.assertEquals
import org.junit.Test

class KeystoreAliasTest {
    /** Two attached libraries on one phone never share a key, nor does a library's password key with its check key. */
    @Test fun aliasesDifferPerLibrary() {
        val aliases = listOf("a", "b").flatMap { listOf(passwordAlias(it), checkAlias(it)) }
        assertEquals(aliases.size, aliases.toSet().size)
        assertEquals("skywing-admin-a", passwordAlias("a"))
        assertEquals("skywing-admin-check-a", checkAlias("a"))
    }
}
