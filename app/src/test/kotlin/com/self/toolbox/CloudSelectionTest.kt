package com.self.toolbox

import com.self.toolbox.pluginapi.ImportMode
import com.self.toolbox.pluginapi.cloudHash
import java.io.File
import kotlinx.serialization.encodeToString
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CloudSelectionTest {
    @get:Rule val folder = TemporaryFolder()
    private val owner = cloudHash("syntheticA".toByteArray())
    private val other = cloudHash("syntheticB".toByteArray())
    private fun restart(selection: Selection): Selection {
        val file = File(folder.root, "settings.json")
        file.atomic(wire.encodeToString(selection))
        return wire.decodeFromString<Selection>(file.readText()).recover(folder.root)
    }

    @Test fun prematureOwnershipIsClearedAndCancellationSurvivesRestart() {
        val old = Selection(owner, true, enabled = setOf("todo", "meals"), owned = setOf("todo", "meals"))
        val pending = restart(old)
        assertTrue(pending.owned.isEmpty())
        assertTrue(pending.paused("todo"))
        assertTrue(pending.paused("meals"))
        val stopped = restart(pending.select(emptySet()))
        assertFalse(stopped.paused("todo"))
        assertFalse(stopped.paused("meals"))
        assertFalse(stopped.sharedCommitted)
    }

    @Test fun durableCheckpointWinsAfterInterruptAndSiblingCancellation() {
        val chosen = Selection(owner, true).select(setOf("habits", "todo"))
        File(folder.root, "$owner/todo.json").atomic("""{"success":10}""")
        val restarted = restart(chosen)
        assertEquals(setOf("todo"), restarted.owned)
        val paused = restart(restarted.select(emptySet()).login(other, null))
        assertTrue(paused.sharedCommitted)
        assertTrue(paused.paused("todo"))
        assertFalse(paused.paused("habits"))
        assertTrue(paused.enabled.isEmpty())
        assertTrue(paused.switching)
    }

    @Test fun sameAccountKeepsOnlyReaderAndNewAccountNeedsConsent() {
        val original = Selection(owner, true, legacy = true, enabled = setOf("reader"), owned = setOf("reader"))
        val same = restart(original.login(owner, null))
        assertEquals("a2d78a0f06", same.account!!.take(10))
        assertEquals(setOf("reader"), same.enabled)
        assertTrue(same.legacy)
        assertEquals(emptySet<String>(), restart(same.login(other, null)).enabled)
    }

    @Test fun explicitImportResumesOnlyForSelectedAccountAndCanBeAbandoned() {
        val skipped = Selection(owner, true).select(setOf("meals")).copy(imports = mapOf("meals" to ImportMode.LOCAL))
        val stored = restart(skipped.completed("meals"))
        assertEquals(ImportMode.LOCAL, stored.imports["meals"])
        val adding = restart(stored.copy(imports = mapOf("meals" to ImportMode.INCLUDE)))
        assertEquals(ImportMode.INCLUDE, adding.login(owner, null).imports["meals"])
        assertTrue(adding.login(other, null).imports.isEmpty())
        assertTrue(adding.select(emptySet()).imports.isEmpty())
        assertEquals(ImportMode.DONE, restart(adding.completed("meals")).imports["meals"])
    }
}
