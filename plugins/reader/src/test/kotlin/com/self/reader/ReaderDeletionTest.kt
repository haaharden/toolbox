package com.self.reader

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderDeletionTest {
    @get:Rule val storage = TemporaryFolder()
    @Test fun rollbackCrashRecoveryAndManagedFilesOnly() {
        val dir = storage.newFolder()
        val op = ReaderDeletion(dir)
        val id = "a".repeat(64)
        val body = dir.resolve("b-$id").apply { writeText("body") }
        val index = dir.resolve("m-$id").apply { writeText("index") }
        val other = dir.resolve("b-" + "b".repeat(64)).apply { writeText("other") }
        assertThrows(IllegalStateException::class.java) { op.remove(id, emptySet()) { error("disk full") } }
        assertEquals("body", body.readText())
        assertEquals("index", index.readText())
        assertTrue(body.renameTo(dir.resolve("b-$id.removing")))
        op.recover(emptySet())
        assertEquals("body", body.readText())
        assertThrows(IllegalArgumentException::class.java) { op.remove("../other", emptySet()) {} }
        op.remove(id, emptySet()) {}
        assertFalse(body.exists() || index.exists())
        assertEquals("other", other.readText())
        op.remove(id, emptySet()) {} // Metadata only
        dir.resolve("m-$id.removing").writeText("stale")
        op.recover(setOf(id))
        assertEquals(listOf(other), dir.listFiles()!!.toList())
    }
}
