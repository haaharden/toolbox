package com.self.phonetodo

import com.self.phonetodo.data.ThoughtRepository
import com.self.phonetodo.domain.ThoughtEngine
import com.self.phonetodo.model.Thought
import com.self.phonetodo.model.ThoughtData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files
import java.time.ZoneId
import java.time.ZonedDateTime

class ThoughtUnitTests {

    @Test
    fun thoughtEngine_sortPlacesPinnedFirstThenRecentUpdate() {
        val list = listOf(
            Thought(id = "a", title = "普通旧", updatedAt = 100L, pinned = false),
            Thought(id = "b", title = "普通新", updatedAt = 300L, pinned = false),
            Thought(id = "c", title = "置顶旧", updatedAt = 50L, pinned = true),
            Thought(id = "d", title = "置顶新", updatedAt = 200L, pinned = true),
        )
        val sorted = ThoughtEngine.sortThoughts(list)
        assertEquals(listOf("d", "c", "b", "a"), sorted.map { it.id })
    }

    @Test
    fun thoughtEngine_previewLineSkipsLeadingDividerAndNormalizesWhitespace() {
        val content = "\n—— 12月1日 ——\n   第一段   真正的思考内容  \n第二段内容"
        assertEquals("第一段 真正的思考内容", ThoughtEngine.previewLine(content))

        val onlyDivider = "—— 12月1日 ——"
        assertEquals("—— 12月1日 ——", ThoughtEngine.previewLine(onlyDivider))

        assertEquals("", ThoughtEngine.previewLine("   \n  \n "))
    }

    @Test
    fun thoughtEngine_insertDateDividerFormatsAndPositionsCursor() {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = ZonedDateTime.parse("2026-12-01T14:30:00+08:00").toInstant().toEpochMilli()

        val (emptyNext, emptyCursor) = ThoughtEngine.insertDateDivider("", 0, nowMs, zone)
        assertEquals("—— 12月1日 ——\n", emptyNext)
        assertEquals(emptyNext.length, emptyCursor)

        val (appendNext, appendCursor) = ThoughtEngine.insertDateDivider("第一段思考", 5, nowMs, zone)
        assertEquals("第一段思考\n\n—— 12月1日 ——\n", appendNext)
        assertEquals(appendNext.length, appendCursor)

        val (midNext, midCursor) = ThoughtEngine.insertDateDivider("前半段\n后半段", 4, nowMs, zone)
        assertEquals("前半段\n\n—— 12月1日 ——\n后半段", midNext)
        assertEquals("前半段\n\n—— 12月1日 ——\n".length, midCursor)
    }

    @Test
    fun thoughtEngine_mergeResolvesLwwAndPrunesOldTombstones() {
        val now = 100L * 86_400_000L
        val oldDeleted = now - ThoughtEngine.TOMBSTONE_TTL_MS - 1_000L
        val recentDeleted = now - 1_000L

        val local = ThoughtData(
            thoughts = listOf(
                Thought(id = "t1", title = "本地旧版", content = "old", createdAt = 100L, updatedAt = 1_000L),
                Thought(id = "t2", title = "本地删除", content = "x", createdAt = 100L, updatedAt = recentDeleted, deletedAt = recentDeleted),
                Thought(id = "t3", title = "过期墓碑", content = "y", createdAt = 100L, updatedAt = oldDeleted, deletedAt = oldDeleted),
            ),
        )
        val remote = ThoughtData(
            thoughts = listOf(
                Thought(id = "t1", title = "云端新版", content = "new", pinned = true, createdAt = 100L, updatedAt = 2_000L),
                Thought(id = "t2", title = "云端未删", content = "x", createdAt = 100L, updatedAt = recentDeleted - 5_000L),
                Thought(id = "t4", title = "仅云端新增", content = "hello", createdAt = 100L, updatedAt = 3_000L),
            ),
        )

        val merged = ThoughtEngine.merge(local, remote, nowMs = now)
        val byId = merged.thoughts.associateBy { it.id }

        assertEquals(3, merged.thoughts.size)
        assertEquals("云端新版", byId["t1"]?.title)
        assertTrue(byId["t1"]?.pinned == true)
        assertNotNull(byId["t2"]?.deletedAt)
        assertNull(byId["t3"])
        assertEquals("仅云端新增", byId["t4"]?.title)
        assertEquals(2, merged.activeThoughts().size)
    }

    @Test
    fun thoughtRepository_crudRestoreAndPersistenceRoundTrip() {
        val dir = Files.createTempDirectory("thought-repo-test").toFile()
        try {
            val repo = ThoughtRepository(dir)
            assertTrue(repo.data.value.activeThoughts().isEmpty())

            val created = repo.addThought(
                title = "关于精力管理",
                content = "早起两小时做最难的事。",
                pinned = false,
                nowMs = 1_000L,
            )
            assertNotNull(created)
            assertEquals(1, repo.data.value.activeThoughts().size)

            val updated = repo.updateThought(
                thoughtId = created!!.id,
                title = "关于精力管理 v2",
                content = "早起两小时做最难的事。\n\n—— 12月1日 ——\n下午少刷手机。",
                pinned = true,
                nowMs = 2_000L,
            )
            assertNotNull(updated)
            assertTrue(updated!!.pinned)

            val toggled = repo.togglePinned(created.id, nowMs = 3_000L)
            assertFalse(toggled!!.pinned)

            val deleted = repo.deleteThought(created.id, nowMs = 4_000L)
            assertNotNull(deleted)
            assertTrue(repo.data.value.activeThoughts().isEmpty())

            repo.restoreThought(deleted!!, nowMs = 5_000L)
            assertEquals(1, repo.data.value.activeThoughts().size)

            // Reload from disk to verify atomic persistence
            val reloaded = ThoughtRepository(dir)
            val persisted = reloaded.data.value.activeThoughts().single()
            assertEquals("关于精力管理 v2", persisted.title)
            assertTrue(persisted.content.contains("下午少刷手机"))
        } finally {
            dir.deleteRecursively()
        }
    }
}
