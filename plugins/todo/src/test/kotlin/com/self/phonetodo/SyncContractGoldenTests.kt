package com.self.phonetodo

import com.self.phonetodo.data.JournalRepository
import com.self.phonetodo.data.RewardRepository
import com.self.phonetodo.data.ThoughtRepository
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.domain.JournalEngine
import com.self.phonetodo.domain.RewardEngine
import com.self.phonetodo.domain.SyncMerger
import com.self.phonetodo.domain.ThoughtEngine
import com.self.phonetodo.model.Category
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.JournalData
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.Plan
import com.self.phonetodo.model.StageFocus
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Reminder
import com.self.phonetodo.model.Repeat
import com.self.phonetodo.model.RepeatKind
import com.self.phonetodo.model.RewardData
import com.self.phonetodo.model.RewardLedgerEntry
import com.self.phonetodo.model.RewardLedgerKind
import com.self.phonetodo.model.ThoughtData
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import com.self.phonetodo.sync.GithubSyncManager
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.Base64
import java.util.TimeZone

class SyncContractGoldenTests {
    @Rule @JvmField val directory = TemporaryFolder()

    private val json = Json

    @Test fun lwwTieBreak() = checkTodoMerge("lww-tie-break")

    @Test fun reminderFireVsEdit() = checkTodoMerge("reminder-fire-vs-edit")

    @Test fun stableOrdering() = checkTodoMerge("stable-ordering")

    @Test fun habitCrdt() = checkTodoMerge("habit-crdt")

    @Test fun thoughtJournalMerge() {
        val fixture = fixture("thought-journal-merge")
        val now = fixture.timestamp("nowMs")
        val thoughts = fixture.document<JsonObject>("thoughts")
        checkMerge<ThoughtData>(thoughts, now, ThoughtEngine::merge)
        val journals = fixture.document<JsonObject>("journals")
        checkMerge<JournalData>(journals, now, JournalEngine::merge)
    }

    @Test fun ergonomicFieldsMerge() {
        val fixture = fixture("ergonomic-fields-merge")
        val now = fixture.timestamp("nowMs")
        checkCloudMerge(fixture.document("todos"), now, TodoData.serializer(), TodoData(), SyncMerger::merge)
        checkCloudMerge(fixture.document("journals"), now, JournalData.serializer(), JournalData(), JournalEngine::merge)
    }

    @Test fun customPointsAndReflectionsMerge() {
        val fixture = fixture("custom-points-reflections")
        val now = fixture.timestamp("nowMs")
        checkCloudMerge(fixture.document("todos"), now, TodoData.serializer(), TodoData(), SyncMerger::merge)
        checkCloudMerge(fixture.document("journals"), now, JournalData.serializer(), JournalData(), JournalEngine::merge)
        val reminderCases = fixture.getValue("reflectionReminderCases").jsonArray
        assertTrue("Expected reflectionReminderCases in golden fixture", reminderCases.isNotEmpty())
        for (caseEl in reminderCases) {
            val caseObj = caseEl.jsonObject
            checkCloudMerge(caseObj, now, JournalData.serializer(), JournalData(), JournalEngine::merge)
        }
    }

    @Test fun ergonomicFieldsParticipateInCanonicalTies() {
        val first = TodoData(
            todos = listOf(Todo("t", "Todo", createdAt = 1, priority = "p0")),
            plans = listOf(Plan("p", "Plan", createdAt = 1, stage = "later")),
            stageFocus = StageFocus("Focus", 1, listOf("A", "Z")),
        )
        val second = first.copy(
            todos = first.todos.map { it.copy(priority = "p3") },
            plans = first.plans.map { it.copy(stage = "now") },
            stageFocus = first.stageFocus.copy(guardrails = listOf("Z", "A")),
        )
        checkMerge(first, second, second, 1, SyncMerger::merge)

        val low = JournalEntry("j", "2026-12-05", createdAt = 1, energyLevel = -1)
        val high = low.copy(energyLevel = 8)
        checkMerge(
            JournalData(entries = listOf(low)), JournalData(entries = listOf(high)),
            JournalData(entries = listOf(high.copy(energyLevel = 5))), 1, JournalEngine::merge,
        )
    }

    @Test fun ergonomicUploadPreservesUnknownFieldsAndKeepsVersions() {
        val todo = TodoRepository(directory.newFolder()).also { it.addTodo("Local", priority = "p1", nextStep = "Start") }
        val journal = JournalRepository(directory.newFolder()).also { it.addEntry("2026-12-05", "Local", "Body") }
        val todoPath = GithubSyncManager.SYNC_FILE_PATH
        val journalPath = GithubSyncManager.JOURNALS_SYNC_FILE_PATH
        val transport = TestSyncTransport(mapOf(
            todoPath to """{"todos":[{"id":"desktop","text":"Cloud","priority":"p0","focusOrder":2,"futureTodo":true}],
                "stageFocus":{"updatedAt":1,"guardrails":["One thing"],"futureFocus":{"mode":1}}}""",
            journalPath to """{"entries":[{"id":"desktop","dateKey":"2026-12-05","energyLevel":-3000000000,
                "tomorrowOneThing":"Walk","futureJournal":[1,2]}]}""",
        ))
        assertTrue(GithubSyncManager.syncFiles("owner/repo", "token", todo, transport, journalRepository = journal).uploaded)
        fun saved(path: String) = json.parseToJsonElement(transport.files.getValue(path).rawText).jsonObject
        val todoDoc = saved(todoPath)
        assertEquals(JsonPrimitive(6), todoDoc["version"])
        val (localTodo, cloudTodo) = todoDoc.getValue("todos").jsonArray.map { it.jsonObject }
        assertEquals(JsonPrimitive("p1"), localTodo["priority"])
        assertEquals(JsonPrimitive("Start"), localTodo["nextStep"])
        assertEquals(JsonPrimitive("p0"), cloudTodo["priority"])
        assertEquals(JsonPrimitive(2), cloudTodo["focusOrder"])
        assertEquals(JsonPrimitive(true), cloudTodo["futureTodo"])
        val focus = todoDoc.getValue("stageFocus").jsonObject
        assertEquals(json.parseToJsonElement("""["One thing"]"""), focus["guardrails"])
        assertEquals(json.parseToJsonElement("""{"mode":1}"""), focus["futureFocus"])
        val journalDoc = saved(journalPath)
        assertEquals(JsonPrimitive(1), journalDoc["version"])
        val cloudEntry = journalDoc.getValue("entries").jsonArray.last().jsonObject
        assertEquals(JsonPrimitive(1), cloudEntry["energyLevel"])
        assertEquals(JsonPrimitive("Walk"), cloudEntry["tomorrowOneThing"])
        assertEquals(json.parseToJsonElement("[1,2]"), cloudEntry["futureJournal"])
        assertFalse(GithubSyncManager.syncFiles("owner/repo", "token", todo, transport, journalRepository = journal).uploaded)
    }

    @Test fun cloudErgonomicFieldsAcceptIntegralJsonNumbersAndEmitCanonicalIntegers() {
        val todo = TodoRepository(directory.newFolder()).also { it.addTodo("Local") }
        val journal = JournalRepository(directory.newFolder()).also { it.addEntry("2026-12-05", "Local", "Body") }
        val todoPath = GithubSyncManager.SYNC_FILE_PATH
        val journalPath = GithubSyncManager.JOURNALS_SYNC_FILE_PATH
        val transport = TestSyncTransport(mapOf(
            todoPath to """{"todos":[{"id":"decimal","text":"First","focusOrder":1.0},
                {"id":"exponent","text":"Second","focusOrder":2e0}]}""",
            journalPath to """{"entries":[{"id":"within","dateKey":"2026-12-05","energyLevel":4.0},
                {"id":"above","dateKey":"2026-12-05","energyLevel":8.0},
                {"id":"below","dateKey":"2026-12-05","energyLevel":-3.0}]}""",
        ))

        val report = GithubSyncManager.syncFiles("owner/repo", "token", todo, transport, journalRepository = journal)

        assertTrue(report.skippedFiles.isEmpty())
        assertEquals(setOf(todoPath, journalPath), transport.writes.toSet())
        fun fields(path: String, collection: String, field: String) =
            json.parseToJsonElement(transport.files.getValue(path).rawText).jsonObject.getValue(collection).jsonArray
                .map { it.jsonObject }.associate { it.getValue("id").jsonPrimitive.content to it.getValue(field) }
        val focus = fields(todoPath, "todos", "focusOrder")
        assertEquals(JsonPrimitive(1), focus["decimal"])
        assertEquals(JsonPrimitive(2), focus["exponent"])
        val energy = fields(journalPath, "entries", "energyLevel")
        assertEquals(JsonPrimitive(4), energy["within"])
        assertEquals(JsonPrimitive(5), energy["above"])
        assertEquals(JsonPrimitive(1), energy["below"])
    }

    @Test fun cloudErgonomicFieldsRejectFractionsAndInvalidIntegralValues() {
        val todoPath = GithubSyncManager.SYNC_FILE_PATH
        val journalPath = GithubSyncManager.JOURNALS_SYNC_FILE_PATH
        for ((focus, energy) in listOf("1.5" to "2.5", "4.0" to "9007199254740992.0", "\"1.0\"" to "\"2.0\"")) {
            val todo = TodoRepository(directory.newFolder())
            val journal = JournalRepository(directory.newFolder())
            val todoDoc = """{"todos":[{"id":"t","text":"Focus","focusOrder":$focus}]}"""
            val journalDoc = """{"entries":[{"id":"j","dateKey":"2026-12-05","energyLevel":$energy}]}"""
            val transport = TestSyncTransport(mapOf(todoPath to todoDoc, journalPath to journalDoc))

            val report = GithubSyncManager.syncFiles("owner/repo", "token", todo, transport, journalRepository = journal)

            assertEquals(setOf(todoPath, journalPath), report.skippedFiles.toSet())
            assertEquals(GithubSyncManager.RemoteFile("initial", todoDoc), transport.files[todoPath])
            assertEquals(GithubSyncManager.RemoteFile("initial", journalDoc), transport.files[journalPath])
            assertTrue(transport.writes.isEmpty())
        }
    }

    @Test fun rewardLedgerCap() {
        val fixture = fixture("reward-ledger-cap")
        val series = fixture.document<JsonObject>("ledgerSeries")
        val prefix = series.getValue("idPrefix").jsonPrimitive.content
        val digits = series.getValue("idDigits").jsonPrimitive.int
        val entry = series.document<JsonObject>("entry")
        fun expand(side: String): RewardData {
            val input = fixture.document<RewardData>(side)
            val bounds = series.getValue(side).jsonArray.map { it.jsonPrimitive.int }
            val generated = (bounds[0]..bounds[1]).map { index ->
                val id = prefix + index.toString().padStart(digits, '0')
                json.decodeFromJsonElement(RewardLedgerEntry.serializer(), JsonObject(entry + ("id" to JsonPrimitive(id))))
            }
            return input.copy(ledger = input.ledger + generated)
        }
        val now = fixture.timestamp("nowMs")
        val expected = expand("expected")
        checkMerge(expand("left"), expand("right"), expected, now, RewardEngine::merge)
        assertEquals(600, expected.ledger.size)
        assertEquals(fixture.getValue("expectedBalance").jsonPrimitive.int, expected.availableBalance())
    }

    @Test fun laterRewardSurvivesWhetherItArrivesBeforeOrAfterUndo() {
        val fixture = fixture("reward-ledger-cap")
        val now = fixture.timestamp("nowMs")
        val delivery = fixture.document<JsonObject>("deliveryOrder")
        val earlier = delivery.document<RewardData>("earlier")
        val later = delivery.document<RewardData>("later")
        val undo = delivery.document<RewardData>("undo")
        val expected = delivery.document<RewardData>("expected")
        val beforeUndo = RewardEngine.merge(earlier, later, now)
        assertEquals(200L, beforeUndo.ledger.single { it.id == "b" }.revokedAt)
        val outcomes = listOf(
            RewardEngine.merge(beforeUndo, undo, now),
            RewardEngine.merge(undo, beforeUndo, now),
            RewardEngine.merge(RewardEngine.merge(earlier, undo, now), later, now),
            RewardEngine.merge(earlier, RewardEngine.merge(later, undo, now), now),
        )
        for (outcome in outcomes) {
            assertEquals(expected, outcome)
            assertEquals(delivery.getValue("expectedBalance").jsonPrimitive.int, outcome.availableBalance())
            assertEquals(outcome, RewardEngine.merge(outcome, outcome, now))
        }
    }

    @Test fun ledgerCapRecomputesDeduplicationWhenItDropsTheEarliestAward() {
        val fixture = fixture("reward-ledger-cap")
        val now = fixture.timestamp("nowMs")
        val delivery = fixture.document<JsonObject>("deliveryOrder")
        val earlier = delivery.document<RewardData>("earlier")
        val later = delivery.document<RewardData>("later")
        val entry = earlier.ledger.single()
        val filler = (1..599).map { entry.copy(id = "filler-$it", pointsDelta = 1, sourceKey = null, createdAt = 300) }
        val marked = RewardEngine.merge(earlier, later, now)
        val capped = RewardEngine.merge(marked, RewardData(ledger = filler), now)

        assertEquals(600, capped.ledger.size)
        assertEquals(later.ledger.single(), capped.ledger.last())
        assertEquals(capped, RewardEngine.merge(capped, capped, now))
    }

    @Test fun legacyRevocationBeforeCreationStaysRevokedWithoutPropagating() {
        val legacy = RewardLedgerEntry(
            id = "legacy", kind = RewardLedgerKind.EARN, pointsDelta = 5, title = "Check",
            dayKey = "2026-12-05", sourceKey = "source", createdAt = 1000, revokedAt = 900,
        )
        val earlier = legacy.copy(id = "earlier", createdAt = 800, revokedAt = null)
        val merged = RewardEngine.normalizeLedger(listOf(legacy.copy(revokedAt = null), legacy, earlier))

        assertEquals(listOf(legacy, earlier), merged)
        assertEquals(listOf(earlier), RewardData(ledger = merged).activeLedger())
    }

    @Test fun undoingDeduplicatedLocalAwardRevokesTheActiveRemoteAward() {
        for (batch in listOf(false, true)) {
            val rewards = RewardRepository(directory.newFolder())
            val todo = Todo("todo", "Task", rewardPoints = 5)
            val at = 1000L
            val local = rewards.awardForTodoCompleted(todo, "2026-12-05", at).entries.single()
            val earlier = local.copy(id = "remote-award", createdAt = at - 100)
            val merged = rewards.mergeFromSync(RewardData(ledger = listOf(earlier)), at)
            assertEquals(at, merged.ledger.single { it.id == local.id }.revokedAt)
            assertEquals(listOf(earlier), merged.activeLedger())
            assertEquals(5, merged.availableBalance())

            if (batch) assertEquals(1, rewards.revokeEntries(listOf(local.id), at + 1))
            else assertTrue(rewards.revokeEntry(local.id, at + 1))

            val undone = rewards.data.value
            assertEquals(listOf(at + 1, at + 1), undone.ledger.map { it.revokedAt })
            assertEquals(0, undone.availableBalance())
            assertEquals(undone, RewardEngine.merge(RewardData(ledger = listOf(earlier)), undone, at + 2))
        }
    }

    @Test fun sameMillisecondRewardUndoPropagatesAndAllowsReaward() {
        val rewards = RewardRepository(directory.newFolder())
        val todo = Todo("todo", "Task", rewardPoints = 5)
        val day = "2026-12-05"
        val at = 1000L
        val awarded = rewards.awardForTodoCompleted(todo, day, at).entries.single()
        assertTrue(rewards.revokeEntry(awarded.id, at))
        val mirrored = awarded.copy(id = "remote-copy")
        val replacement = rewards.awardForTodoCompleted(todo, day, at).entries.single()
        val merged = rewards.mergeFromSync(RewardData(ledger = listOf(mirrored)), at)

        assertEquals(at + 1, merged.ledger.single { it.id == mirrored.id }.revokedAt)
        assertEquals(listOf(replacement), merged.activeLedger())
    }

    @Test fun repeatingParentSubtasks() {
        val fixture = fixture("repeating-parent-subtasks")
        val now = fixture.timestamp("nowMs")
        val initial = fixture.document<TodoData>("initial")
        val expected = fixture.document<TodoData>("expected")
        withTimeZone(fixture.getValue("localTimeZone").jsonPrimitive.content) {
            for (entry in listOf("manualToggleId", "lastChildToggleId")) {
                val todoRepo = TodoRepository(directory.newFolder())
                todoRepo.updateData { initial }
                val result = todoRepo.toggleTodoDone(fixture.getValue(entry).jsonPrimitive.content, now)!!
                assertEquals(entry, fixture.timestamp("expectedNextAt"), result.advancedNextAt)
                assertEquals(entry, "parent", result.advancedTodo?.id)
                assertEquals(entry, expected, todoRepo.data.value)
                assertTrue(todoRepo.undoTodoToggle(result, now + 1))
                val restored = todoRepo.data.value.todos.zip(initial.todos).map { (actual, prior) ->
                    actual.copy(updatedAt = prior.updatedAt)
                }
                assertEquals(initial.todos, restored)
            }
        }
    }

    @Test fun completingLastChildCreditsBothTasksAndUndoRevokesBothAwards() = withTimeZone("UTC") {
        val day = "2026-12-05"
        val now = Instant.parse("2026-12-05T09:00:00Z").toEpochMilli()
        val daily = Reminder(day, "10:00", "UTC", Repeat(RepeatKind.DAILY), nextAt = now + 3_600_000L)
        for (reminder in listOf(null, daily)) {
            val local = directory.newFolder()
            val todoRepo = TodoRepository(local)
            val rewards = RewardRepository(local)
            val parent = Todo("parent", "Routine", createdAt = 10, reminder = reminder, rewardPoints = 5)
            val child = Todo("child", "Step", createdAt = 20, parentId = parent.id, rewardPoints = 2)
            todoRepo.updateData { it.copy(todos = listOf(parent, child)) }

            val result = todoRepo.toggleTodoDone(child.id, now)!!
            val award = rewards.applyTodoToggle(result, day, now)
            assertEquals(parent, result.completedParent)
            assertEquals(reminder == null, result.advancedNextAt == null)
            assertEquals(7, award.totalPoints)
            assertEquals(mapOf("todo:parent:$day:custom" to 5, "todo:child:$day:custom" to 2),
                award.entries.associate { it.sourceKey to it.pointsDelta })
            assertEquals(7, rewards.data.value.availableBalance())

            assertTrue(todoRepo.undoTodoToggle(result, now + 1))
            assertEquals(2, rewards.revokeEntries(award.entries.map { it.id }, now + 1))
            assertEquals(0, rewards.data.value.availableBalance())
            assertEquals(listOf(parent.id, child.id), todoRepo.data.value.activeTodos().filter { !it.done }.map { it.id })
        }
    }

    @Test fun undoFinishAndParentDeletePreserveIndependentlyDeletedChild() {
        val todoRepo = TodoRepository(directory.newFolder())
        val parent = Todo("parent", "Routine", createdAt = 10,
            reminder = Reminder("2026-12-05", "09:00", "UTC", Repeat(RepeatKind.DAILY)))
        val live = Todo("live", "Live child", createdAt = 12, parentId = parent.id)
        val deleted = Todo("deleted", "Deleted child", createdAt = 13, parentId = parent.id, updatedAt = 20, deletedAt = 20)
        todoRepo.updateData { it.copy(todos = listOf(parent, live, deleted)) }

        val finish = todoRepo.finishTodoPermanently(parent.id, now = 30)!!
        assertTrue(todoRepo.undoTodoChange(finish, now = 31))
        assertEquals(listOf(parent.copy(updatedAt = 31), live.copy(updatedAt = 31), deleted), todoRepo.data.value.todos)

        val deletion = todoRepo.deleteTodo(parent.id, now = 40)!!
        assertTrue(todoRepo.data.value.activeTodos().isEmpty())
        assertTrue(todoRepo.undoTodoChange(deletion, now = 41))
        assertEquals(listOf(parent.copy(updatedAt = 41), live.copy(updatedAt = 41), deleted), todoRepo.data.value.todos)
    }

    @Test fun staleEditorCannotRestoreRemoteTombstone() {
        val local = directory.newFolder()
        val todoRepo = TodoRepository(local)
        val todo = Todo("todo", "Original", createdAt = 10)
        val deleted = todo.copy(deletedAt = 20, updatedAt = 20)
        todoRepo.updateData { it.copy(todos = listOf(todo)) }
        todoRepo.mergeFromSync(TodoData(todos = listOf(deleted)), nowMs = 30)
        var callbacks = 0
        todoRepo.onDataMutated = { _, _ -> callbacks++ }

        assertFalse(todoRepo.updateTodo(todo.copy(text = "Stale edit")))
        assertEquals(listOf(deleted), todoRepo.data.value.todos)
        assertEquals(listOf(deleted), TodoRepository(local).data.value.todos)
        assertEquals(0, callbacks)
    }

    @Test fun categoryCollapseRefreshesLocalUiWithoutChangingSyncVersion() {
        val local = directory.newFolder()
        val todoRepo = TodoRepository(local)
        val category = Category("cat", "Original", updatedAt = 0)
        todoRepo.updateData { it.copy(categories = listOf(category)) }
        val syncFlags = mutableListOf<Boolean>()
        todoRepo.onDataMutated = { _, triggerSync -> syncFlags.add(triggerSync) }
        todoRepo.toggleCategoryCollapsed(category.id)
        todoRepo.toggleCategoryCollapsed(null)

        assertEquals(category.copy(collapsed = true), todoRepo.data.value.categories.single())
        assertEquals(listOf(false, false), syncFlags)
        assertEquals(category.copy(collapsed = true), TodoRepository(local).data.value.categories.single())
        val remoteRename = category.copy(name = "Remote rename", updatedAt = 21)
        todoRepo.mergeFromSync(TodoData(categories = listOf(remoteRename)), nowMs = 30)
        assertEquals(remoteRename.copy(collapsed = true), todoRepo.data.value.categories.single())
        assertTrue(todoRepo.data.value.inboxCollapsed)
    }

    @Test fun undecodableFilesStayInCloudAndOtherFilesStillSync() {
        val malformed = mapOf(
            "sync-data.json" to "{broken",
            "thoughts.json" to " ",
            "journals.json" to """{"entries":[12]}""",
            "rewards.json" to """{"ledger":{}}""",
        )
        for ((badPath, content) in malformed) {
            val local = directory.newFolder()
            val todo = TodoRepository(local).also { it.addTodo("Local Todo") }
            val thoughts = ThoughtRepository(local).also { it.addThought("Local Thought", "Body") }
            val journal = JournalRepository(local).also { it.addEntry("2026-12-05", "Local Journal", "Body", null) }
            val rewards = RewardRepository(local)
            val transport = TestSyncTransport(mapOf(badPath to content))

            val report = GithubSyncManager.syncFiles("owner/repo", "token", todo, transport, rewards, thoughts, journal)

            assertTrue(badPath, report.uploaded)
            assertEquals(listOf(badPath), report.skippedFiles)
            assertEquals(malformed.keys - badPath, transport.writes.toSet())
            assertEquals(GithubSyncManager.RemoteFile("initial", content), transport.files[badPath])
        }
    }

    @Test fun largeCloudFileUsesGitBlobWithUncachedRequests() {
        val cloud = "{\"todos\":[],\"desktopExtension\":\"测试\"}"
        val encoded = Base64.getEncoder().encodeToString(cloud.toByteArray(Charsets.UTF_8))
        val paths = mutableListOf<String>()
        val fakeClient = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("GET", request.method)
            assertEquals("api.github.com", request.url.host)
            assertEquals("no-cache", request.header("Cache-Control"))
            assertEquals("no-cache", request.header("Pragma"))
            assertEquals("Bearer token", request.header("Authorization"))
            val path = request.url.encodedPath
            paths.add(path)
            val body = when (path) {
                "/repos/owner/repo/contents/sync-data.json" ->
                    """{"sha":"abc123","content":"","download_url":"https://raw.githubusercontent.com/ignored"}"""
                "/repos/owner/repo/git/blobs/abc123" -> """{"encoding":"base64","content":"$encoded"}"""
                else -> error("Unexpected request $path")
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()

        val result = GithubSyncManager.fetchRemoteRawFile(fakeClient, "owner/repo", "token", "sync-data.json") {
            error("File exists")
        }
        assertEquals(GithubSyncManager.RemoteFile("abc123", cloud), result)
        assertEquals(listOf("/repos/owner/repo/contents/sync-data.json", "/repos/owner/repo/git/blobs/abc123"), paths)
    }

    @Test fun onlyTodoDocumentCollapseFieldsUseRemoteValuesOnUpload() {
        val merged = json.parseToJsonElement("""{
            "inboxCollapsed":true,
            "categories":[{"id":"c","collapsed":true},{"id":"new","collapsed":true}],
            "todos":[{"id":"t","reminder":{"collapsed":true,"inboxCollapsed":true}}],
            "habits":[{"id":"h","checkUpdatedAt":{"2026-12-05":20}}]
        }""")
        val remote = json.parseToJsonElement("""{
            "inboxCollapsed":false,
            "categories":[{"id":"c","collapsed":true,"desktop":1}],
            "todos":[{"id":"t","reminder":{"collapsed":false,"inboxCollapsed":false,"desktop":2}}],
            "habits":[{"id":"h","checkUpdatedAt":{"2026-12-04":10}}]
        }""")
        val expected = json.parseToJsonElement("""{
            "inboxCollapsed":false,
            "categories":[{"id":"c","collapsed":true,"desktop":1},{"id":"new","collapsed":false}],
            "todos":[{"id":"t","reminder":{"collapsed":true,"inboxCollapsed":true,"desktop":2}}],
            "habits":[{"id":"h","checkUpdatedAt":{"2026-12-05":20}}]
        }""")
        assertEquals(expected, GithubSyncManager.preserveRemoteFields(merged, remote))
    }

    @Test fun changesDuringAllThreeUploadsAreReportedAsPending() {
        val todoRepo = TodoRepository(directory.newFolder())
        todoRepo.addTodo("Before sync")
        var uploads = 0
        var file: GithubSyncManager.RemoteFile? = null
        val transport = object : GithubSyncManager.SyncTransport {
            override fun verifyPrivateRepo(repo: String, token: String) = Unit
            override fun fetchRemoteFile(repo: String, token: String, path: String) = file
            override fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?) {
                assertEquals(file?.sha, sha)
                file = GithubSyncManager.RemoteFile("sha-${++uploads}", content)
                todoRepo.addTodo("During upload $uploads")
            }
        }
        val report = GithubSyncManager.syncFiles("owner/repo", "token", todoRepo, transport)
        assertEquals(3, uploads)
        assertTrue(report.uploaded)
        assertEquals(listOf(GithubSyncManager.SYNC_FILE_PATH), report.pendingFiles)
    }

    @Test fun putFailureStillAppliesPulledReminderRemoval() = checkPulledReminderOnUploadFailure(PullFailure.PUT)

    @Test fun exhaustedShaConflictsApplyLatestPulledReminderRemoval() = checkPulledReminderOnUploadFailure(PullFailure.CONFLICTS)

    @Test fun failedRetryGetStillAppliesLastPulledReminderRemoval() = checkPulledReminderOnUploadFailure(PullFailure.RETRY_GET)

    private enum class PullFailure { PUT, CONFLICTS, RETRY_GET }

    private fun checkPulledReminderOnUploadFailure(failure: PullFailure) {
        val todoRepo = TodoRepository(directory.newFolder())
        val now = System.currentTimeMillis()
        val reminder = Reminder("2026-12-05", "09:00", "UTC", nextAt = now - 10_000L)
        val stale = Todo("stale", "Stale reminder", createdAt = now - 20_000L, reminder = reminder)
        val local = Todo("local", "Local changes still need upload", createdAt = now)
        val remote = stale.copy(reminder = null, updatedAt = now)
        todoRepo.updateData { it.copy(todos = listOf(local, stale)) }
        val triggerSync = mutableListOf<Boolean>()
        todoRepo.onDataMutated = { _, trigger -> triggerSync.add(trigger) }
        var gets = 0
        var puts = 0
        val transport = object : GithubSyncManager.SyncTransport {
            override fun verifyPrivateRepo(repo: String, token: String) = Unit

            override fun fetchRemoteFile(repo: String, token: String, path: String): GithubSyncManager.RemoteFile {
                gets++
                if (failure == PullFailure.RETRY_GET && gets == 2) throw IOException("GET 503")
                val pulled = if (failure == PullFailure.CONFLICTS && gets < 3) {
                    stale.copy(text = "Earlier remote edit", updatedAt = now - 1L)
                } else remote
                val content = json.encodeToString(TodoData.serializer(), TodoData(todos = listOf(pulled)))
                return GithubSyncManager.RemoteFile("sha-$gets", content)
            }

            override fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?) {
                puts++
                assertEquals("sha-$gets", sha)
                if (failure == PullFailure.PUT) throw IOException("PUT failed")
                throw GithubSyncManager.ShaConflictException("PUT 409")
            }
        }
        val result = runCatching { GithubSyncManager.syncFiles("owner/repo", "token", todoRepo, transport) }
        when (failure) {
            PullFailure.PUT -> {
                assertEquals("PUT failed", result.exceptionOrNull()?.message)
                assertEquals(1, gets)
                assertEquals(1, puts)
            }
            PullFailure.CONFLICTS -> {
                val report = result.getOrThrow()
                assertFalse(report.uploaded)
                assertEquals(listOf(GithubSyncManager.SYNC_FILE_PATH), report.pendingFiles)
                assertEquals(3, gets)
                assertEquals(3, puts)
            }
            PullFailure.RETRY_GET -> {
                assertEquals("GET 503", result.exceptionOrNull()?.message)
                assertEquals(2, gets)
                assertEquals(1, puts)
            }
        }
        assertEquals(listOf(local, remote), todoRepo.data.value.todos)
        assertEquals(listOf(false), triggerSync)
        assertNull(todoRepo.advanceReminderAfterFired(stale.id, reminder.nextAt!!))
    }

    @Test fun malformedJournalContentPreservesRemoteBytesAndSha() {
        val path = GithubSyncManager.JOURNALS_SYNC_FILE_PATH
        val malformed = listOf(
            """{"entries":[{"id":"j","dateKey":"2026-12-05","createdAt":"1000"}]}""",
            """{"entries":[],"desktopExtension":{"items":[true,broken]}}""",
            """{"entries":[{"id":"j","dateKey":"2026-12-05","createdAt":1000}],"notes":"one
two"}""",
        )
        for (content in malformed) {
            val local = directory.newFolder()
            val todo = TodoRepository(local).also { it.addTodo("Local Todo") }
            val journal = JournalRepository(local).also { it.addEntry("2026-12-05", "Local Journal", "Body") }
            val prior = journal.data.value
            val transport = TestSyncTransport(mapOf(path to content))

            val report = GithubSyncManager.syncFiles("owner/repo", "token", todo, transport, journalRepository = journal)

            assertEquals(listOf(path), report.skippedFiles)
            assertEquals(listOf(GithubSyncManager.SYNC_FILE_PATH), transport.writes)
            assertEquals(GithubSyncManager.RemoteFile("initial", content), transport.files[path])
            assertEquals(prior, journal.data.value)
        }
    }

    @Test fun uploadedOrderConvergesWithoutDroppingUnknownFields() {
        val fixture = fixture("stable-ordering")
        val todoRepo = TodoRepository(directory.newFolder())
        todoRepo.updateData { fixture.document<TodoData>("left") }
        val remote = fixture.document<JsonObject>("right")
        val extended = JsonObject(remote + mapOf(
            "desktopField" to json.parseToJsonElement("""{"prefs":[1,2]}"""),
            "stageFocus" to json.parseToJsonElement("""{"desktopState":{"pinned":true}}"""),
            "todos" to json.parseToJsonElement("""[
                {"id":"a","text":"A","createdAt":20,"desktopColor":"blue"},
                {"id":"c","text":"C","createdAt":10,"desktopColor":"red"},
                {"id":"b","text":"B","createdAt":20,"desktopColor":"green"}
            ]"""),
        ))
        val path = GithubSyncManager.SYNC_FILE_PATH
        val transport = TestSyncTransport(mapOf(path to extended.toString()))
        assertTrue(GithubSyncManager.syncFiles("owner/repo", "token", todoRepo, transport).uploaded)
        val saved = json.parseToJsonElement(transport.files.getValue(path).rawText).jsonObject
        assertEquals(extended["desktopField"], saved["desktopField"])
        assertEquals(extended["stageFocus"]?.jsonObject?.get("desktopState"), saved["stageFocus"]?.jsonObject?.get("desktopState"))
        assertEquals(JsonPrimitive(false), saved["inboxCollapsed"])
        assertEquals(listOf("a", "b", "c"), saved.getValue("todos").jsonArray.map { it.jsonObject.getValue("id").jsonPrimitive.content })
        assertEquals(listOf("blue", "green", "red"), saved.getValue("todos").jsonArray.map { it.jsonObject.getValue("desktopColor").jsonPrimitive.content })
        assertEquals(fixture.document<TodoData>("expected"), todoRepo.data.value)
        assertFalse(GithubSyncManager.syncFiles("owner/repo", "token", todoRepo, transport).uploaded)
        assertEquals(listOf(path), transport.writes)
    }

    @Test fun expiredHabitCancellationIsAppliedBeforeDiscardingItsLog() {
        val todoRepo = TodoRepository(directory.newFolder())
        val old = System.currentTimeMillis() - 91 * 86_400_000L
        val day = "2026-01-01"
        val habit = Habit("habit", "Habit", createdAt = old - 10, completedDates = listOf(day))
        todoRepo.updateData { it.copy(habits = listOf(habit)) }
        val remote = TodoData(habits = listOf(habit.copy(completedDates = emptyList(), checkUpdatedAt = mapOf(day to old))))
        val path = GithubSyncManager.SYNC_FILE_PATH
        val transport = TestSyncTransport(mapOf(path to json.encodeToString(TodoData.serializer(), remote)))

        assertTrue(GithubSyncManager.syncFiles("owner/repo", "token", todoRepo, transport).uploaded)
        val expected = habit.copy(completedDates = emptyList())
        assertEquals(expected, todoRepo.data.value.habits.single())
        assertEquals(expected, json.decodeFromString<TodoData>(transport.files.getValue(path).rawText).habits.single())
        assertFalse(GithubSyncManager.syncFiles("owner/repo", "token", todoRepo, transport).uploaded)
    }

    @Test fun movingToTodayClearsOverdueOneTimeReminderAndMovesFutureReminder() = withTimeZone("UTC") {
        val todoRepo = TodoRepository(directory.newFolder())
        val today = "2026-12-05"
        val now = Instant.parse("2026-12-05T10:00:00Z").toEpochMilli()
        val old = Todo("old", "Overdue", reminder = Reminder("2026-12-04", "10:00", "UTC", nextAt = now - 86_400_000L))
        val future = Todo("future", "Future", reminder = Reminder("2026-12-06", "12:00", "UTC", nextAt = now + 93_600_000L))
        todoRepo.updateData { it.copy(todos = listOf(old, future)) }

        todoRepo.setTodoPlan(old.id, PlanScope.DAY, today, now)
        todoRepo.setTodoPlan(future.id, PlanScope.DAY, today, now)
        assertNull(todoRepo.data.value.todos.first().reminder)
        assertEquals(Reminder(today, "12:00", "UTC", nextAt = now + 7_200_000L), todoRepo.data.value.todos.last().reminder)
    }

    @Test fun movingFiredRepeatingReminderToTodayClearsFiredState() = withTimeZone("UTC") {
        val today = "2026-12-05"
        val firedAt = Instant.parse("2026-12-05T09:00:00Z").toEpochMilli()
        val now = firedAt + 3_600_000L
        val reminder = Reminder(today, "09:00", "UTC", Repeat(RepeatKind.DAILY),
            nextAt = firedAt + 86_400_000L, lastFiredAt = firedAt)
        val todoRepo = TodoRepository(directory.newFolder())
        val todo = Todo("recurring", "Recurring", reminder = reminder)
        val upcoming = Todo("upcoming", "Upcoming", reminder = reminder.copy(nextAt = now + 3_600_000L, lastFiredAt = null))
        todoRepo.updateData { it.copy(todos = listOf(todo, upcoming)) }

        todoRepo.setTodoPlan(todo.id, PlanScope.DAY, today, now)
        todoRepo.setTodoPlan(upcoming.id, PlanScope.DAY, today, now)
        assertEquals(reminder.copy(nextAt = firedAt, lastFiredAt = null), todoRepo.data.value.todos.first().reminder)
        assertEquals(upcoming.reminder, todoRepo.data.value.todos.last().reminder)
    }

    @Test fun sendingPlanDeduplicatesWhenDefaultReminderCrossesMidnight() = withTimeZone("UTC") {
        val todoRepo = TodoRepository(directory.newFolder())
        val plan = Plan("plan", "Plan title")
        todoRepo.updateData { it.copy(plans = listOf(plan)) }
        val now = Instant.parse("2026-12-05T23:45:01Z").toEpochMilli()
        val created = todoRepo.sendPlanToTodayTodo(plan.id, "2026-12-05", "UTC", now).todo!!
        val second = todoRepo.sendPlanToTodayTodo(plan.id, "2026-12-05", "UTC", now)

        assertTrue(second.alreadyExists)
        assertEquals(created, second.todo)
        assertEquals(plan.id, created.planId)
        assertNull(created.parentId)
        assertEquals("2026-12-05", created.planTarget)
        assertEquals("00:16", created.reminder?.time)
        assertEquals(listOf(created), todoRepo.data.value.todos)
    }

    private fun checkTodoMerge(name: String) {
        val fixture = fixture(name)
        checkMerge<TodoData>(fixture, fixture.timestamp("nowMs"), SyncMerger::merge)
    }

    private fun <T> checkCloudMerge(
        input: JsonObject, now: Long, serializer: KSerializer<T>, empty: T, merge: (T, T, Long) -> T,
    ) {
        fun decode(side: String) = GithubSyncManager.decodeRemote(input.getValue(side).jsonObject, serializer, empty)
        checkMerge(decode("left"), decode("right"), decode("expected"), now, merge)
    }

    private inline fun <reified T> checkMerge(input: JsonObject, now: Long, noinline merge: (T, T, Long) -> T) =
        checkMerge(input.document<T>("left"), input.document<T>("right"), input.document<T>("expected"), now, merge)

    private fun <T> checkMerge(left: T, right: T, expected: T, now: Long, merge: (T, T, Long) -> T) {
        assertEquals("left + right", expected, merge(left, right, now))
        assertEquals("right + left", expected, merge(right, left, now))
        assertEquals("canonical result + itself", expected, merge(expected, expected, now))
    }

    private fun fixture(name: String): JsonObject =
        json.parseToJsonElement(File("contract/golden/$name.json").readText()).jsonObject

    private fun JsonObject.timestamp(key: String): Long = getValue(key).jsonPrimitive.long

    private inline fun <reified T> JsonObject.document(key: String): T = json.decodeFromString(getValue(key).toString())

    private fun withTimeZone(id: String, test: () -> Unit) {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(id))
            test()
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    private class TestSyncTransport(initial: Map<String, String>) : GithubSyncManager.SyncTransport {
        val files = initial.mapValues { GithubSyncManager.RemoteFile("initial", it.value) }.toMutableMap()
        val writes = mutableListOf<String>()

        override fun verifyPrivateRepo(repo: String, token: String) = Unit

        override fun fetchRemoteFile(repo: String, token: String, path: String): GithubSyncManager.RemoteFile? = files[path]

        override fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?) {
            assertEquals(files[path]?.sha, sha)
            writes.add(path)
            files[path] = GithubSyncManager.RemoteFile("upload-${writes.size}", content)
        }
    }
}
