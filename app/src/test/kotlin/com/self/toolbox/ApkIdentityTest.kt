package com.self.toolbox

import org.junit.Assert.assertThrows
import org.junit.Test

class ApkIdentityTest {
    private val installed = ApkIdentity("com.self.zai", setOf("signer-a", "signer-b"), Int.MAX_VALUE.toLong())
    private val update = installed.copy(versionCode = installed.versionCode + 1)

    @Test
    fun `newer version with the same package and all current signers passes`() {
        installed.requireValidUpdate(update.copy(signingDigests = setOf("signer-b", "signer-a")))
    }

    @Test
    fun `different package is rejected`() {
        assertThrows(IllegalArgumentException::class.java) {
            installed.requireValidUpdate(update.copy(packageName = "another.package"))
        }
    }

    @Test
    fun `signers are required on both packages`() {
        val unsignedUpdate = update.copy(signingDigests = emptySet())
        val unsignedInstalled = installed.copy(signingDigests = emptySet())
        assertThrows(IllegalArgumentException::class.java) { installed.requireValidUpdate(unsignedUpdate) }
        assertThrows(IllegalArgumentException::class.java) { unsignedInstalled.requireValidUpdate(update) }
        assertThrows(IllegalArgumentException::class.java) { unsignedInstalled.requireValidUpdate(unsignedUpdate) }
    }

    @Test
    fun `different or partially matching signer sets are rejected`() {
        for (signers in listOf(setOf("other"), setOf("signer-a"), installed.signingDigests + "other")) {
            assertThrows(IllegalArgumentException::class.java) {
                installed.requireValidUpdate(update.copy(signingDigests = signers))
            }
        }
    }

    @Test
    fun `equal and lower version codes are rejected`() {
        for (version in listOf(installed.versionCode, installed.versionCode - 1)) {
            assertThrows(IllegalArgumentException::class.java) {
                installed.requireValidUpdate(update.copy(versionCode = version))
            }
        }
    }
}
