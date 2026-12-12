package com.self.toolbox

import com.self.phonetodo.data.*
import com.self.phonetodo.sync.TodoCloud
import com.self.phonetodo.sync.TodoStores
import com.self.toolbox.pluginapi.CloudFiles
import com.self.toolbox.pluginapi.CloudScope
import com.self.phonetodo.model.MealType
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.net.URI

/** Launched twice by desktop tests/drive.test.ts, with separate processes and one synthetic profile. */
class DriveInteropTest {
    @Test fun sharedSamplesPreserveExtensionsAndScopeBoundaries() {
        val folder = File("../plugins/todo/contract/drive")
        val files = object : CloudFiles {
            override fun checkActive() {}
            override fun names() = emptySet<String>()
            override fun read(name: String): ByteArray = error("read")
            override fun put(name: String, bytes: ByteArray) = error("write")
        }
        for (key in listOf("todo", "habits")) {
            val node = json(File(folder, "$key.json").readBytes())
            assertEquals(key, node.str("scope"))
            val data = node.getValue("data").jsonObject
            val adapter = TodoCloud({ error("must not touch legacy accounts") }, key == "habits")
            val merged = adapter.reconcile(data, listOf(data), false, files, null)
            val todo = merged.getValue("todos").jsonObject
            if (key == "todo") {
                assertFalse("habits" in todo)
                assertEquals("保留", todo.getValue("todos").jsonArray.single().jsonObject.str("extensionV1"))
            } else {
                assertFalse("todos" in todo)
                assertEquals("早读", todo.getValue("habits").jsonArray.single().jsonObject.str("name"))
                assertEquals("20:15", merged.getValue("journals").jsonObject.str("reflectionReminderTime"))
            }
        }
    }
    @Test fun roundTrip() {
        val server = System.getenv("TOOLBOX_TEST_DRIVE")
        assumeTrue(!server.isNullOrEmpty())
        val endpoint = URI(server)
        require(endpoint.host == "127.0.0.1" && endpoint.port > 0)
        val root = File(requireNotNull(System.getenv("TOOLBOX_TEST_PROFILE"))).apply { mkdirs() }
        val client = Drive.client().newBuilder().addInterceptor { chain ->
            val url = chain.request().url.newBuilder().scheme("http").host(endpoint.host).port(endpoint.port).build()
            chain.proceed(chain.request().newBuilder().url(url).build())
        }.build()
        val drive = Drive("synthetic", client) {}
        val owner = drive.identify()
        fun <T> store(type: Class<T>): T = type.getDeclaredConstructor(File::class.java).newInstance(root)
        val reward = store(RewardRepository::class.java)
        val tasks = TodoRepository::class.java.getDeclaredConstructor(File::class.java, RewardRepository::class.java).newInstance(root, reward)
        val thoughts = store(ThoughtRepository::class.java)
        val data = TodoStores(tasks, store(JournalRepository::class.java), thoughts, reward)
        val step = System.getenv("TOOLBOX_TEST_STEP")
        if (step == "edit") {
            val reader = drive.collection("ToolboxReader-v1-",DriveIndex())
            val record = json(reader.read(reader.names().single { it.startsWith("r-") }))
            val body = reader.read("b-" + record.str("id")).decodeToString()
            assertTrue(body.contains("const tide=3"))
            val image = java.util.Base64.getDecoder().decode(body.substringAfter("base64,").substringBefore(")"))
            assertEquals(64, ImageIO.read(image.inputStream()).width)
            val next = JsonObject(record + mapOf("device" to JsonPrimitive("android-test"),
                "stamp" to JsonPrimitive(record.str("stamp").toLong()+1), "position" to buildJsonObject {
                    put("paragraph",2); put("offset",1); put("spine","潮位"); put("anchor","pre-1")
                })).toString().toByteArray()
            reader.put("r-" + com.self.toolbox.pluginapi.cloudHash(next),next)
            val handoff = requireNotNull(reader.handoff)
            val cells = handoff.readRows(handoff.sheet("reader.inbox","阅读收件"))
            assertEquals(2,cells.size)
            assertEquals("观察潮位",cells[0].jsonArray.last().jsonPrimitive.content)
        }
        if (step in listOf("edit", "reconnect", "verify")) {
            val phone = File(root, if (step != "verify") "source" else "replacement").apply { mkdirs() }
            fun <T> open(type: Class<T>, dir: String): T = type.getDeclaredConstructor(File::class.java)
                .newInstance(File(phone, dir).apply { mkdirs() })
            // Internal constructors let tests exercise the real storage without an Android Context.
            val meal = open(MealRepository::class.java, "photos")
            meal.activeOwner = { owner }
            val mealScope = Class.forName("com.self.phonetodo.sync.MealCloud").constructors.single().newInstance(
                { meal }, { _: CloudFiles -> emptyList<Any>() }) as CloudScope
            if (step == "edit") {
                meal.consent(owner)
                val bytes = ByteArrayOutputStream().apply {
                    ImageIO.write(BufferedImage(17, 13, BufferedImage.TYPE_INT_RGB), "jpg", this)
                }.toByteArray()
                meal.addCapturedMeal(MealType.DINNER, bytes, note = "换机晚餐")
            } else if (step == "verify") {
                assertTrue(meal.data.value.records.isEmpty())
            }
            val replica = Replica(File(phone, "cloud"), mealScope)
            replica.protect()
            replica.run(drive)
            replica.run(drive)
            val archive = File(phone,"cloud/meals-backup")
            val manifest = requireNotNull(archive.listFiles()?.single { it.name.startsWith("manifest-") })
            assertEquals("manifest-" + com.self.toolbox.pluginapi.cloudHash(manifest.readBytes()) + ".json",manifest.name)
            val entries = json(manifest.readBytes())
            assertTrue(entries.keys.any { it.startsWith("source/b-") })
            entries.forEach { (key,size) ->
                val stored = File(archive,key).readBytes()
                assertEquals(size.jsonPrimitive.int,stored.size)
                assertEquals(key.takeLast(64), com.self.toolbox.pluginapi.cloudHash(stored))
            }
            val fresh = open(MealRepository::class.java, "photos")
            val row = fresh.data.value.records.single()
            assertEquals("换机晚餐", row.note)
            assertEquals(17, ImageIO.read(fresh.imageFileFor(row)).width)
            if (step == "reconnect") {
                val job = fresh.data.value.jobs.getValue(row.id)
                assertEquals("待确认", job.status)
                assertEquals("样例餐", job.candidates.single().summary)
            }
            if (step == "verify") assertTrue(fresh.data.value.jobs.isEmpty())
        }
        val todo = Replica(File(root, "cloud"), TodoCloud({ data }, false))
        val habits = Replica(File(root, "cloud"), TodoCloud({ data }, true))
        todo.run(drive)
        if (step == "edit") {
            assertTrue(tasks.data.value.habits.isEmpty())
            val item = tasks.data.value.todos.single { it.text == "桌面发起" }
            tasks.toggleTodoDone(item.id)
            thoughts.addThought("手机发起")
            habits.run(drive)
            tasks.toggleHabitCheck(tasks.data.value.habits.single { it.name == "晨读" }.id, "2026-12-01")
            // Go offline with durable local edits and no further network operations in this process.
        } else if (step == "reconnect") {
            todo.run(drive)
            habits.run(drive)
        } else {
            assertEquals("桌面回写", thoughts.data.value.thoughts.single().title)
            assertTrue(tasks.data.value.todos.single { it.text == "桌面发起" }.done)
            assertTrue(tasks.data.value.habits.single().completedDates.contains("2026-12-01"))
            habits.run(drive)
        }
    }
}
