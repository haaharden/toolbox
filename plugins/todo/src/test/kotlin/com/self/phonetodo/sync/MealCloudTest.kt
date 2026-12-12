package com.self.phonetodo.sync

import com.self.phonetodo.data.MealRepository
import com.self.phonetodo.data.SettingsRepository
import com.self.phonetodo.domain.MealEngine
import com.self.phonetodo.model.*
import com.self.toolbox.pluginapi.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO

class MealCloudTest {
    @get:Rule val storage = TemporaryFolder()
    @Test fun todoOnlyConfigurationIsNotConsentForTheSerializedMealDefault() {
        val folder = storage.newFolder()
        val repo = MealRepository(storage.newFolder())
        val settings = SettingsRepository(folder)
        settings.update { it.copy(githubSyncEnabled = true, githubSyncRepo = "fixture/old") }
        val manager = MealSyncManager(repo, SettingsRepository(folder))
        assertFalse(manager.hasLegacySource())
        val meal = repo.addCapturedMeal(MealType.LUNCH, byteArrayOf(1, 2, 3))
        assertFalse(manager.hasLegacySource())
        val original = repo.data.value
        repo.driveReplace(original, original.copy(records = listOf(meal.copy(imageUploaded = true))))
        assertTrue(manager.hasLegacySource())
        repo.driveReplace(repo.data.value, original)
        settings.update { it.copy(mealRepoConfigured = true) }
        assertTrue(MealSyncManager(repo, SettingsRepository(folder)).hasLegacySource())
        settings.update { it.copy(mealRepoConfigured = false, mealSyncRepo = "fixture/custom") }
        assertTrue(MealSyncManager(repo, SettingsRepository(folder)).hasLegacySource())
    }
    @Test fun migrateReadOnlyVerifyPhotoRetryAndRestoreOnCleanPhone() {
        val photos = mutableMapOf<String, ByteArray>()
        var uploads = 0
        var mode = ImportMode.AUTO
        val files = object : CloudFiles {
            override val importMode get() = mode
            override fun names() = photos.keys
            override fun read(name: String) = photos.getValue(name).also { check(cloudHash(it) == name.drop(2)) }
            override fun put(name: String, bytes: ByteArray) { uploads++; photos[name] = bytes }
            override fun checkActive() {}
        }
        val jpeg = ByteArrayOutputStream().apply { ImageIO.write(BufferedImage(4, 5, BufferedImage.TYPE_INT_RGB), "jpg", this) }.toByteArray()
        val source = MealRepository(storage.newFolder())
        val current = source.addCapturedMeal(MealType.LUNCH, jpeg, note = "午餐")
        val folder = "meals/2026-01-01"
        val old = "breakfast-0800-abc"
        val meta = MealMetaPayload(id = "abc", dateKey = "2026-01-01", mealType = "breakfast", capturedAt = 1L, imagePath = "$folder/$old.jpg")
        val transport = object : MealSyncManager.MealTransport {
            override fun verifyPrivateRepo(repo: String, token: String) {}
            override fun getFileSha(repo: String, token: String, path: String): String? = error("write")
            override fun putBinaryFile(repo: String, token: String, path: String, bytes: ByteArray, message: String, sha: String?) = error("write")
            override fun postWebhook(url: String, payloadJson: String) = error("AI")
            override fun listDirectory(repo: String, token: String, dirPath: String) =
                (if (dirPath == "meals") listOf("2026-01-01") else listOf("$old.jpg", "$old.json", "$old.analysis.json")).map {
                    MealSyncManager.RemoteDirEntry(it, "$dirPath/$it", "fixture")
                }
            override fun fetchTextFile(repo: String, token: String, path: String) = if (path.endsWith("analysis.json"))
                """{"mealId":"abc","summary":"已有分析"}""" else MealEngine.encodeMetaPayloadJson(meta)
        }
        var broken = true
        var reads = 0
        val a = MealCloud({ source }) { guard ->
            reads++
            readOldPhotos(source, transport, "example/repo", "synthetic", guard::checkActive) { if (broken) byteArrayOf() else jpeg }
        }
        val local = a.snapshot()
        val error = runCatching { a.reconcile(local, emptyList(), true, files, null) }.exceptionOrNull()
        assertTrue((error as MigrationIssue).hint.contains("照片缺失"))
        assertEquals(local, a.snapshot())
        mode = ImportMode.LOCAL
        assertEquals(local, a.reconcile(local, emptyList(), true, files, null))
        assertEquals(1, reads)
        broken = false
        mode = ImportMode.INCLUDE
        val merged = a.reconcile(local, emptyList(), false, files, null)
        assertEquals(2, reads)
        mode = ImportMode.DONE
        a.apply(local, merged) {}
        assertEquals(1, uploads)
        assertFalse(merged.toString().contains("webhook"))
        val folderB = storage.newFolder()
        val target = MealRepository(folderB)
        val b = MealCloud({ target }) { emptyList() }
        val empty = b.snapshot()
        val key = photos.keys.single()
        photos[key] = byteArrayOf(1)
        assertTrue(runCatching { b.reconcile(empty, listOf(merged), true, files, null) }.isFailure)
        assertEquals(empty, b.snapshot())
        photos[key] = jpeg
        b.apply(empty, b.reconcile(empty, listOf(merged), true, files, null)) {}
        val reload = MealRepository(folderB)
        assertEquals("已有分析", reload.data.value.records.single { it.id == "abc" }.analysis?.summary)
        val file = reload.imageFileFor(reload.data.value.records.single { it.id == current.id })!!
        assertEquals(5, ImageIO.read(file).height)
        assertEquals(1, uploads)
        target.deleteMeal(current.id)
        val deleted = b.reconcile(b.snapshot(), listOf(merged), false, files, null)
        val back = a.reconcile(a.snapshot(), listOf(deleted), false, files, null)
        a.apply(a.snapshot(), back) {}
        assertEquals(1, source.data.value.activeRecords().size)
        a.apply(a.snapshot(), a.reconcile(a.snapshot(), listOf(back), false, files, merged)) {}
        assertEquals(2, source.data.value.activeRecords().size)
    }
}
