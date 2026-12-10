package com.self.phonetodo

import com.self.phonetodo.data.JournalRepository
import com.self.phonetodo.data.MealRepository
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.data.TodoRepository
import com.self.phonetodo.domain.JournalEngine
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.domain.PlannerEngine
import com.self.phonetodo.domain.SyncMerger
import com.self.phonetodo.domain.dailyReminders
import com.self.phonetodo.domain.mealDailyReminders
import com.self.phonetodo.domain.rearmMeals
import com.self.phonetodo.model.AppSettings
import com.self.phonetodo.model.Habit
import com.self.phonetodo.model.JournalData
import com.self.phonetodo.model.JournalEntry
import com.self.phonetodo.model.MealData
import com.self.phonetodo.model.MealSyncStatus
import com.self.phonetodo.model.MealType
import com.self.phonetodo.model.PlanScope
import com.self.phonetodo.model.Reminder
import com.self.phonetodo.model.Todo
import com.self.phonetodo.model.TodoData
import com.self.phonetodo.sync.GithubSyncManager
import com.self.phonetodo.sync.MealSyncManager
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.time.LocalDate
import java.time.ZoneId

class MealV247UnitTests {

    @Test
    fun legacySettingsJsonDeserializesWithMealDefaultsIntact() {
        val dir = Files.createTempDirectory("legacy_settings_meals").toFile()
        try {
            File(dir, "settings.json").writeText(
                """{"version":2,"githubSyncEnabled":true,"githubSyncRepo":"haaharden/todo-sync"}""",
                Charsets.UTF_8,
            )
            val repo = SettingsRepository(dir)
            val s = repo.settings.value
            assertTrue(s.githubSyncEnabled)
            assertEquals("haaharden/todo-sync", s.githubSyncRepo)
            assertEquals("08:00", s.mealBreakfastTime)
            assertEquals("12:00", s.mealLunchTime)
            assertEquals("18:30", s.mealDinnerTime)
            assertTrue(s.mealRemindedOn.isEmpty())
            assertEquals("haaharden/health-meals", s.mealSyncRepo)
            assertEquals("", s.mealWebhookUrl)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mealRemindersHonorDisabledRecordedSuppressedAndLaterTimeRearm() {
        val dir = Files.createTempDirectory("meal_reminders").toFile()
        try {
            val prefs = SettingsRepository(dir)
            val meals = MealRepository(File(dir, "meals"))
            val zone = ZoneId.of("UTC")
            val day = LocalDate.of(2026, 12, 10)
            val dayKey = day.toString()

            // Default settings schedule all 3 main meals
            val initial = mealDailyReminders(meals.data.value, prefs.settings.value, day, zone)
            assertEquals(listOf(MealType.BREAKFAST, MealType.LUNCH, MealType.DINNER), initial.map { it.mealType })

            // Turning off lunch removes only lunch
            prefs.setMealReminder(MealType.LUNCH, null, day.atTime(7, 0).atZone(zone))
            val withoutLunch = mealDailyReminders(meals.data.value, prefs.settings.value, day, zone)
            assertEquals(listOf(MealType.BREAKFAST, MealType.DINNER), withoutLunch.map { it.mealType })

            // Capturing breakfast silently suppresses breakfast reminder for today
            val bfAt = day.atTime(7, 50).atZone(zone).toInstant().toEpochMilli()
            meals.addCapturedMeal(MealType.BREAKFAST, byteArrayOf(1, 2, 3), capturedAt = bfAt, zone = zone)
            val afterBreakfast = mealDailyReminders(meals.data.value, prefs.settings.value, day, zone)
            assertEquals(listOf(MealType.DINNER), afterBreakfast.map { it.mealType })

            // Once dinner is reminded today, it is suppressed
            prefs.update { it.copy(mealRemindedOn = mapOf("dinner" to dayKey)) }
            assertTrue(mealDailyReminders(meals.data.value, prefs.settings.value, day, zone).isEmpty())

            // Moving dinner to a later still-future time on the same day automatically rearms it
            prefs.setMealReminder(MealType.DINNER, "19:30", day.atTime(18, 45).atZone(zone))
            assertFalse("dinner" in prefs.settings.value.mealRemindedOn)
            val rearmed = mealDailyReminders(meals.data.value, prefs.settings.value, day, zone)
            assertEquals(1, rearmed.size)
            assertEquals(MealType.DINNER, rearmed.first().mealType)
            assertEquals("19:30", rearmed.first().time)

            // Changing to a past time does NOT rearm
            prefs.update { it.copy(mealRemindedOn = mapOf("dinner" to dayKey)) }
            prefs.setMealReminder(MealType.DINNER, "18:00", day.atTime(18, 45).atZone(zone))
            assertEquals(dayKey, prefs.settings.value.mealRemindedOn["dinner"])

            // Next day prunes yesterday's marker via rearmMeals
            val nextDayRearmed = rearmMeals(prefs.settings.value, day.plusDays(1).atTime(6, 0).atZone(zone))
            assertTrue(nextDayRearmed.mealRemindedOn.isEmpty())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mealRepositoryDurabilityQueueNoteRequeueAndCrashRecovery() {
        val dir = Files.createTempDirectory("meal_repo_durable").toFile()
        try {
            val zone = ZoneId.of("UTC")
            val day = LocalDate.of(2026, 12, 10)
            val capturedAt = day.atTime(8, 12).atZone(zone).toInstant().toEpochMilli()

            val repo = MealRepository(dir)
            val record = repo.addCapturedMeal(
                mealType = MealType.BREAKFAST,
                jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0x42),
                capturedAt = capturedAt,
                note = "温热少油",
                zone = zone,
                idOverride = "abc123",
            )
            assertEquals("2026-12-10", record.dateKey)
            assertEquals("breakfast-0812-abc123", record.fileStem)
            assertEquals("meals/2026-12-10/breakfast-0812-abc123.jpg", record.imagePath)
            assertEquals("meals/2026-12-10/breakfast-0812-abc123.json", record.metaPath)
            assertEquals("meals/2026-12-10/breakfast-0812-abc123.analysis.json", record.analysisPath)
            assertNotNull(repo.imageFileFor(record))
            assertEquals(1, repo.pendingUploadRecords().size)

            // Mark uploaded then edit note -> meta must re-queue while image stays uploaded
            repo.markUploadProgress(
                mealId = record.id,
                imageUploaded = true,
                metaUploaded = true,
                webhookNotified = true,
                status = MealSyncStatus.UPLOADED,
            )
            assertTrue(repo.pendingUploadRecords().isEmpty())

            repo.updateNote(record.id, "加了一个鸡蛋")
            val updated = repo.data.value.activeRecords().first()
            assertEquals("加了一个鸡蛋", updated.note)
            assertTrue(updated.imageUploaded)
            assertFalse(updated.metaUploaded)
            assertEquals(MealSyncStatus.PENDING_UPLOAD, updated.syncStatus)
            assertEquals(1, repo.pendingUploadRecords().size)

            // Simulate reload after process restart
            val reloaded = MealRepository(dir)
            assertEquals(1, reloaded.data.value.activeRecords().size)
            assertEquals("加了一个鸡蛋", reloaded.data.value.activeRecords().first().note)
            assertNotNull(reloaded.imageFileFor(reloaded.data.value.activeRecords().first()))

            // Soft delete removes local image file and active record
            reloaded.deleteMeal(record.id)
            assertTrue(reloaded.data.value.activeRecords().isEmpty())
            assertNull(reloaded.imageFileFor(record))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mealContractsAndWebhookValidationEnforceSecurityAndExactSchema() {
        val zone = ZoneId.of("UTC")
        val capturedAt = 1796900000000L
        val dir = Files.createTempDirectory("meal_contract").toFile()
        try {
            val repo = MealRepository(dir)
            val record = repo.addCapturedMeal(
                mealType = MealType.BREAKFAST,
                jpegBytes = byteArrayOf(1, 2, 3),
                capturedAt = capturedAt,
                note = "",
                zone = zone,
                idOverride = "m1",
            )
            val metaJson = MealEngine.encodeMetaPayloadJson(MealEngine.toMetaPayload(record))
            val metaObj = Json.parseToJsonElement(metaJson).jsonObject
            assertEquals("1", metaObj["version"]?.jsonPrimitive?.content)
            assertEquals("m1", metaObj["id"]?.jsonPrimitive?.content)
            assertEquals(record.dateKey, metaObj["dateKey"]?.jsonPrimitive?.content)
            assertEquals("breakfast", metaObj["mealType"]?.jsonPrimitive?.content)
            assertEquals(capturedAt.toString(), metaObj["capturedAt"]?.jsonPrimitive?.content)
            assertEquals(record.imagePath, metaObj["imagePath"]?.jsonPrimitive?.content)
            assertEquals("toolbox-mobile", metaObj["source"]?.jsonPrimitive?.content)

            val webhookJson = MealEngine.encodeWebhookPayloadJson(
                MealEngine.toWebhookPayload(record, "haaharden/health-meals"),
            )
            val hookObj = Json.parseToJsonElement(webhookJson).jsonObject
            assertEquals("meal_uploaded", hookObj["event"]?.jsonPrimitive?.content)
            assertEquals("haaharden/health-meals", hookObj["repo"]?.jsonPrimitive?.content)
            assertEquals("m1", hookObj["mealId"]?.jsonPrimitive?.content)
            assertEquals(record.metaPath, hookObj["metaPath"]?.jsonPrimitive?.content)
            assertEquals(record.imagePath, hookObj["imagePath"]?.jsonPrimitive?.content)

            val analysis = MealEngine.parseAnalysisJson(
                """
                {
                  "version": 1,
                  "mealId": "m1",
                  "dateKey": "2026-12-10",
                  "mealType": "breakfast",
                  "analyzedAt": 1796900060000,
                  "summary": "清淡低硫早餐",
                  "foods": ["白粥", "蒸蛋"],
                  "riskLevel": "low",
                  "siboNotes": "无高硫食材",
                  "detailMarkdown": "详情"
                }
                """.trimIndent(),
            )
            assertNotNull(analysis)
            assertEquals("low", analysis!!.riskLevel)
            assertEquals(listOf("白粥", "蒸蛋"), analysis.foods)
            assertEquals("低风险", MealEngine.riskLevelLabel(analysis.riskLevel))

            // Webhook URL validation
            assertTrue(MealEngine.validateWebhookUrl("").isSuccess)
            assertTrue(MealEngine.validateWebhookUrl("https://hooks.orca.dev/health-coach?token=abc").isSuccess)
            assertTrue(MealEngine.validateWebhookUrl("http://127.0.0.1:8787/webhook").isSuccess)
            assertTrue(MealEngine.validateWebhookUrl("http://localhost:9000/hook").isSuccess)
            assertTrue(MealEngine.validateWebhookUrl("http://[::1]:9000/hook").isSuccess)

            assertTrue(MealEngine.validateWebhookUrl("http://example.com/webhook").isFailure)
            assertTrue(MealEngine.validateWebhookUrl("http://192.168.1.20:8080/hook").isFailure)
            assertTrue(MealEngine.validateWebhookUrl("file:///tmp/hook").isFailure)
            assertTrue(MealEngine.validateWebhookUrl("https://bad url/hook").isFailure)
            assertTrue(MealEngine.validateWebhookUrl("https://").isFailure)

            // Image scaling math
            assertEquals(1280 to 960, MealEngine.computeScaledDimensions(4000, 3000, 1280))
            assertEquals(960 to 1280, MealEngine.computeScaledDimensions(3000, 4000, 1280))
            assertEquals(800 to 600, MealEngine.computeScaledDimensions(800, 600, 1280))
            assertEquals(2, MealEngine.computeInSampleSize(4000, 3000, 1280))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun mealSyncUploadsPhotoMetaTriggersWebhookAndPullsAnalysis() {
        val dir = Files.createTempDirectory("meal_sync_test").toFile()
        try {
            val zone = ZoneId.of("UTC")
            val day = LocalDate.of(2026, 12, 10)
            val capturedAt = day.atTime(8, 12).atZone(zone).toInstant().toEpochMilli()
            val repo = MealRepository(dir)
            val record = repo.addCapturedMeal(
                mealType = MealType.BREAKFAST,
                jpegBytes = byteArrayOf(10, 20, 30),
                capturedAt = capturedAt,
                zone = zone,
                idOverride = "sync1",
            )

            val uploaded = linkedMapOf<String, ByteArray>()
            val webhooks = mutableListOf<Pair<String, String>>()
            val remoteFiles = mutableMapOf<String, String>()

            val fakeTransport = object : MealSyncManager.MealTransport {
                override fun verifyPrivateRepo(repo: String, token: String) = Unit
                override fun getFileSha(repo: String, token: String, path: String): String? =
                    if (path in uploaded) "sha_existing" else null

                override fun putBinaryFile(
                    repo: String,
                    token: String,
                    path: String,
                    bytes: ByteArray,
                    message: String,
                    sha: String?,
                ) {
                    if (path in uploaded && sha == null) {
                        throw GithubSyncManager.ShaConflictException("conflict")
                    }
                    uploaded[path] = bytes
                }

                override fun listDirectory(
                    repo: String,
                    token: String,
                    dirPath: String,
                ): List<MealSyncManager.RemoteDirEntry> =
                    remoteFiles.keys
                        .filter { it.startsWith("$dirPath/") }
                        .map { MealSyncManager.RemoteDirEntry(it.substringAfterLast('/'), it, "sha1") }

                override fun fetchTextFile(repo: String, token: String, path: String): String? =
                    remoteFiles[path]

                override fun postWebhook(url: String, payloadJson: String) {
                    webhooks += url to payloadJson
                }
            }

            // 1. Upload image + meta + fire webhook
            val first = MealSyncManager.runSyncInternal(
                repo = "haaharden/health-meals",
                token = "ghp_test",
                dateKey = "2026-12-10",
                webhookUrl = "https://orca.example.com/hook/health-coach",
                mealRepository = repo,
                transport = fakeTransport,
            )
            assertEquals(1, first.uploadedCount)
            assertEquals(0, first.failedCount)
            assertEquals(1, first.webhookSentCount)
            assertTrue(record.imagePath in uploaded)
            assertTrue(record.metaPath in uploaded)
            assertEquals(1, webhooks.size)
            assertEquals("https://orca.example.com/hook/health-coach", webhooks.first().first)
            val syncedRec = repo.data.value.activeRecords().first()
            assertEquals(MealSyncStatus.UPLOADED, syncedRec.syncStatus)
            assertTrue(syncedRec.webhookNotified)

            // 2. Edit note -> conflict-safe update of meta.json (no duplicate webhook)
            repo.updateNote(record.id, "补充：喝了无糖豆浆")
            val second = MealSyncManager.runSyncInternal(
                repo = "haaharden/health-meals",
                token = "ghp_test",
                dateKey = "2026-12-10",
                webhookUrl = "https://orca.example.com/hook/health-coach",
                mealRepository = repo,
                transport = fakeTransport,
            )
            assertEquals(1, second.uploadedCount)
            assertEquals(0, second.webhookSentCount)
            assertTrue(String(uploaded.getValue(record.metaPath), Charsets.UTF_8).contains("无糖豆浆"))

            // 3. Health-coach writes .analysis.json -> pull attaches analysis cleanly
            remoteFiles[record.analysisPath] = """
                {
                  "version": 1,
                  "mealId": "sync1",
                  "dateKey": "2026-12-10",
                  "mealType": "breakfast",
                  "analyzedAt": 1796900099000,
                  "summary": "蛋白质充足",
                  "foods": ["鸡蛋", "燕麦"],
                  "riskLevel": "medium",
                  "siboNotes": "豆浆含低聚糖，注意腹胀反应",
                  "detailMarkdown": "建议改用无乳糖奶或温水。"
                }
            """.trimIndent()
            val third = MealSyncManager.runSyncInternal(
                repo = "haaharden/health-meals",
                token = "ghp_test",
                dateKey = "2026-12-10",
                webhookUrl = "",
                mealRepository = repo,
                transport = fakeTransport,
            )
            assertEquals(1, third.analysesUpdated)
            val analyzed = repo.data.value.activeRecords().first()
            val analysis = analyzed.analysis
            assertNotNull(analysis)
            assertEquals("medium", analysis!!.riskLevel)
            assertEquals(listOf("鸡蛋", "燕麦"), analysis.foods)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun reflectionReminderFiresWhenNoTopicsExistAndSkipsOnceTodayEntryWritten() {
        val day = LocalDate.of(2026, 12, 10)
        val zone = ZoneId.of("UTC")
        val settings = AppSettings(reflectionReminderTime = "21:30")

        // No reflection topics, no entries today -> still fires generic "今晚反思"
        val pending = dailyReminders(
            data = TodoData(),
            journals = JournalData(reflectionTopics = emptyList(), entries = emptyList()),
            settings = settings,
            day = day,
            zone = zone,
        )
        assertEquals(1, pending.size)
        assertEquals("今晚反思", pending.first().title)
        assertNull(pending.first().habitId)

        // Writing any non-blank reflection entry today silences the reminder
        val done = dailyReminders(
            data = TodoData(),
            journals = JournalData(
                reflectionTopics = emptyList(),
                entries = listOf(JournalEntry(id = "e1", dateKey = day.toString(), content = "今天很踏实")),
            ),
            settings = settings,
            day = day,
            zone = zone,
        )
        assertTrue(done.isEmpty())
    }

    @Test
    fun habitTwoWaySyncPreservesAllFieldsAndTriggersDebouncedSyncOnReminderEditAndCheckIn() {
        val dirA = Files.createTempDirectory("habit_sync_a").toFile()
        val dirB = Files.createTempDirectory("habit_sync_b").toFile()
        try {
            val repoA = TodoRepository(dirA)
            val repoB = TodoRepository(dirB)
            val syncSignals = mutableListOf<Boolean>()
            repoA.onDataMutated = { _, triggerSync -> syncSignals += triggerSync }

            val created = repoA.addHabit(
                name = "早起拉伸",
                reminderTime = "07:30",
                rewardPoints = 10,
            )!!
            assertTrue(syncSignals.last())

            // Update reminderTime, sortOrder, archived -> triggers sync immediately
            repoA.updateHabit(
                created.copy(
                    reminderTime = "08:15",
                    rewardPoints = 15,
                    sortOrder = 2,
                    archived = false,
                ),
            )
            assertTrue(syncSignals.last())
            assertEquals("08:15", repoA.data.value.activeHabits().first().reminderTime)

            // Check-in -> triggers sync immediately
            val dayKey = "2026-12-10"
            val checkTime = 1796900000000L
            assertTrue(repoA.toggleHabitCheck(created.id, dayKey, now = checkTime))
            assertTrue(syncSignals.last())

            // Simulate full GitHub cloud round-trip between device A and device B
            val cloud = mutableMapOf<String, String>()
            val transport = object : GithubSyncManager.SyncTransport {
                override fun verifyPrivateRepo(repo: String, token: String) = Unit
                override fun fetchRemoteFile(repo: String, token: String, path: String): GithubSyncManager.RemoteFile? =
                    cloud[path]?.let { GithubSyncManager.RemoteFile("sha_${it.hashCode()}", it) }

                override fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?) {
                    cloud[path] = content
                }
            }

            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", repoA, transport)
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", repoB, transport)

            val syncedOnB = repoB.data.value.habits.first { it.id == created.id }
            assertEquals("08:15", syncedOnB.reminderTime)
            assertEquals(15, syncedOnB.rewardPoints)
            assertEquals(listOf(dayKey), syncedOnB.completedDates)
            assertEquals(checkTime, syncedOnB.checkUpdatedAt[dayKey])
            assertEquals(2, syncedOnB.sortOrder)
            assertFalse(syncedOnB.archived)
            assertNull(syncedOnB.deletedAt)

            // Archive and soft-delete propagate cleanly via SyncMerger
            val archivedB = syncedOnB.copy(archived = true, updatedAt = syncedOnB.updatedAt + 5_000L)
            val mergedArchived = SyncMerger.merge(
                repoA.data.value,
                repoB.data.value.copy(habits = listOf(archivedB)),
                nowMs = checkTime + 10_000L,
            )
            assertTrue(mergedArchived.habits.first { it.id == created.id }.archived)

            repoB.deleteHabit(created.id)
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", repoB, transport)
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", repoA, transport)
            assertNotNull(repoA.data.value.habits.first { it.id == created.id }.deletedAt)
            assertTrue(repoA.data.value.activeHabits().isEmpty())
        } finally {
            dirA.deleteRecursively()
            dirB.deleteRecursively()
        }
    }

    @Test
    fun sameDayTodosSortByReminderTimeAscendingTimedBeforeUntimedAndClearSortOrderOnTimeEdit() {
        val day = "2026-12-10"
        val tz = "Asia/Shanghai"
        val t0830 = Todo(
            id = "t_0830",
            text = "早会 08:30",
            planScope = PlanScope.DAY,
            planTarget = day,
            reminder = Reminder(date = day, time = "08:30", timeZone = tz),
            createdAt = 100L,
        )
        val t0840 = Todo(
            id = "t_0840",
            text = "站会 08:40",
            planScope = PlanScope.DAY,
            planTarget = day,
            reminder = Reminder(date = day, time = "08:40", timeZone = tz),
            createdAt = 300L, // Created later than 08:30, must still sort AFTER 08:30
        )
        val tUntimed = Todo(
            id = "t_untimed",
            text = "无提醒待办",
            planScope = PlanScope.DAY,
            planTarget = day,
            reminder = null,
            createdAt = 500L, // Created latest, must still sort AFTER timed todos
        )
        val tYesterday = Todo(
            id = "t_yesterday",
            text = "昨日遗留",
            planScope = PlanScope.DAY,
            planTarget = "2026-12-09",
            reminder = Reminder(date = "2026-12-09", time = "20:00", timeZone = tz),
            createdAt = 50L,
        )

        val list = listOf(tUntimed, t0840, t0830, tYesterday)
        val sorted = PlannerEngine.sortPendingTodosForView(list, list.associateBy { it.id })
        assertEquals(listOf("t_yesterday", "t_0830", "t_0840", "t_untimed"), sorted.map { it.id })

        // Two items with explicit manual sortOrder still respect sortOrder
        val manualFirst = t0840.copy(id = "m_1", sortOrder = 0)
        val manualSecond = t0830.copy(id = "m_2", sortOrder = 1)
        val manualSorted = PlannerEngine.sortPendingTodosForView(
            listOf(manualSecond, manualFirst),
            mapOf(manualFirst.id to manualFirst, manualSecond.id to manualSecond),
        )
        assertEquals(listOf("m_1", "m_2"), manualSorted.map { it.id })

        // Editing a todo's reminder time in TodoRepository clears stale sortOrder so it returns to time order
        val dir = Files.createTempDirectory("todo_sort_edit").toFile()
        try {
            val repo = TodoRepository(dir)
            val saved = repo.addTodo(
                text = "改时间测试",
                planScope = PlanScope.DAY,
                planTarget = day,
                reminder = Reminder(date = day, time = "09:00", timeZone = tz),
            )!!
            repo.updateTodo(saved.copy(sortOrder = 0))
            assertEquals(0, repo.data.value.todos.first { it.id == saved.id }.sortOrder)

            repo.updateTodo(saved.copy(sortOrder = 0, reminder = Reminder(date = day, time = "08:30", timeZone = tz)))
            assertNull(repo.data.value.todos.first { it.id == saved.id }.sortOrder)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun journalReflectionReminderMigratesSyncsAndRearmsLocalDelivery() {
        val dirA = Files.createTempDirectory("journal_rem_a").toFile()
        val dirB = Files.createTempDirectory("journal_rem_b").toFile()
        try {
            val todoA = TodoRepository(dirA)
            val todoB = TodoRepository(dirB)
            val journalA = JournalRepository(dirA)
            val journalB = JournalRepository(dirB)
            val settingsA = SettingsRepository(dirA)

            // 1. Legacy AppSettings.reflectionReminderTime migrates into JournalData once
            settingsA.update { it.copy(reflectionReminderTime = "21:15") }
            assertTrue(journalA.migrateLegacyReflectionReminder(settingsA.settings.value.reflectionReminderTime, now = 100L))
            settingsA.update { it.copy(reflectionReminderTime = null) }
            assertEquals("21:15", journalA.data.value.reflectionReminderTime)
            assertEquals(100L, journalA.data.value.reflectionReminderUpdatedAt)
            // Subsequent migration is a no-op once reflectionReminderUpdatedAt > 0
            assertFalse(journalA.migrateLegacyReflectionReminder("20:00", now = 150L))
            assertEquals("21:15", journalA.data.value.reflectionReminderTime)

            // 2. Local edit updates JournalData and triggers debounced sync
            val syncSignals = mutableListOf<Boolean>()
            journalA.onDataMutated = { _, triggerSync -> syncSignals += triggerSync }
            journalA.setReflectionReminder("22:00", now = 200L)
            assertEquals(listOf(true), syncSignals)
            assertEquals("22:00", journalA.data.value.reflectionReminderTime)
            assertEquals(200L, journalA.data.value.reflectionReminderUpdatedAt)

            // 3. Sync to device B via GitHub transport
            val cloud = mutableMapOf<String, String>()
            val transport = object : GithubSyncManager.SyncTransport {
                override fun verifyPrivateRepo(repo: String, token: String) = Unit
                override fun fetchRemoteFile(repo: String, token: String, path: String): GithubSyncManager.RemoteFile? =
                    cloud[path]?.let { GithubSyncManager.RemoteFile("sha_${it.hashCode()}", it) }

                override fun putRemoteFile(repo: String, token: String, path: String, content: String, sha: String?) {
                    cloud[path] = content
                }
            }
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", todoA, transport, journalRepository = journalA)
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", todoB, transport, journalRepository = journalB)
            assertEquals("22:00", journalB.data.value.reflectionReminderTime)
            assertEquals(200L, journalB.data.value.reflectionReminderUpdatedAt)

            // 4. Clearing on device B with newer timestamp propagates null back to device A
            journalB.setReflectionReminder(null, now = 300L)
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", todoB, transport, journalRepository = journalB)
            GithubSyncManager.syncFiles("haaharden/todo-sync", "tok", todoA, transport, journalRepository = journalA)
            assertNull(journalA.data.value.reflectionReminderTime)
            assertEquals(300L, journalA.data.value.reflectionReminderUpdatedAt)

            // 5. DailyReminders honors JournalData.reflectionReminderTime as single source of truth
            val day = LocalDate.of(2026, 12, 10)
            val zone = ZoneId.of("UTC")
            // Cleared in JournalData (updatedAt > 0) -> no reminder even if legacy settings had a value
            assertTrue(
                dailyReminders(
                    data = TodoData(),
                    journals = journalA.data.value,
                    settings = AppSettings(reflectionReminderTime = "21:30"),
                    day = day,
                    zone = zone,
                ).isEmpty(),
            )
            // Set in JournalData -> reminder scheduled & local reflectionRemindedOn rearms on future shift
            journalA.setReflectionReminder("22:30", now = 400L)
            val scheduled = dailyReminders(
                data = TodoData(),
                journals = journalA.data.value,
                settings = AppSettings(reflectionReminderTime = null),
                day = day,
                zone = zone,
            )
            assertEquals(1, scheduled.size)
            assertEquals("22:30", scheduled.first().time)

            settingsA.update { it.copy(reflectionRemindedOn = day.toString()) }
            settingsA.rearmReflectionIfFuture("21:00", "22:30", day.atTime(21, 30).atZone(zone))
            assertNull(settingsA.settings.value.reflectionRemindedOn)
        } finally {
            dirA.deleteRecursively()
            dirB.deleteRecursively()
        }
    }

    @Test
    fun reflectionTopicPromptFormatsMultilineHorizontallyWithMiddleDot() {
        assertEquals("饮食 · 运动 · 久坐", JournalEngine.formatPromptInline("饮食\n运动\n\n  久坐  "))
        assertEquals("饮食 · 运动", JournalEngine.formatPromptInline("饮食\r\n  \r\n运动"))
        assertEquals("单行提示词", JournalEngine.formatPromptInline("  单行提示词  "))
        assertEquals("", JournalEngine.formatPromptInline("  \n \r\n "))
    }
}
