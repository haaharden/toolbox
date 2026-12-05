package com.self.toolbox.pluginapi

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64

data class VerifiedBundleManifest(
    val id: String,
    val tag: String,
    val sha256Hex: String,
    val sizeBytes: Long,
    val issuedAt: String,
    val minHostApi: Int = ToolboxSdkVersion.HOST_API_LEVEL,
)

/**
 * Shared cryptographic verifier for independently hot-updated plugin components (such as Zai's Pi
 * JS kernel) and dynamic `.zip`/`.tbx` mini-app plugin bundles.
 *
 * Uses pure JCA (`SHA256withECDSA` + `SHA-256`) and `kotlinx.serialization` so it works identically
 * on Android API 29+ and pure JVM unit tests.
 */
object SignedBundleVerifier {

    // Trusted ECDSA P-256 SPKI public key corresponding to `keystore/pi-hot-signing-private.pem`.
    const val DEFAULT_PUBLIC_KEY_SPKI_B64 =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE5kc7euXRMHJ6NNJviDNDiedn5v4oth+rsWHSLaiY/kogWZy50Xt8PguX/DCvFy30rCEuOgAE8+65WZQro/0Uhg=="

    private val json = Json { ignoreUnknownKeys = true }

    fun verifyBundle(
        manifestJson: String,
        bundleBytes: ByteArray,
        expectedTag: String = "",
        expectedId: String = "",
        minSizeBytes: Long = 1L,
        publicKeySpkiBase64: String = DEFAULT_PUBLIC_KEY_SPKI_B64,
        contentValidator: ((ByteArray) -> Unit)? = null,
    ): Result<VerifiedBundleManifest> = runCatching {
        require(manifestJson.isNotBlank()) { "签名清单为空，已拒绝加载" }
        require(bundleBytes.size.toLong() >= minSizeBytes) { "下载的更新包不完整" }

        val envelope = json.parseToJsonElement(manifestJson).jsonObject
        val payloadRaw = envelope.stringField("payload")
        val signatureB64 = envelope.stringField("signature").trim()
        require(payloadRaw.isNotBlank() && signatureB64.isNotBlank()) {
            "签名清单格式无效：缺少 payload 或 signature"
        }

        val pubBytes = Base64.getDecoder().decode(publicKeySpkiBase64.trim())
        val pubKey = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(pubBytes))
        val sigBytes = Base64.getDecoder().decode(signatureB64)

        val verifier = Signature.getInstance("SHA256withECDSA")
        verifier.initVerify(pubKey)
        verifier.update(payloadRaw.toByteArray(Charsets.UTF_8))
        require(verifier.verify(sigBytes)) { "发布者数字签名验证失败，已拒绝加载" }

        val payload = json.parseToJsonElement(payloadRaw).jsonObject
        val manifestId = payload.stringField("id").ifBlank { payload.stringField("pluginId") }.trim()
        val manifestTag = payload.stringField("tag").ifBlank { payload.stringField("version") }.trim()
        val expectedSha = payload.stringField("sha256").trim().lowercase()
        val expectedSize = payload["size"]?.jsonPrimitive?.longOrNull ?: -1L
        val issuedAt = payload.stringField("issuedAt").trim()
        val minHostApi = payload["minHostApi"]?.jsonPrimitive?.intOrNull ?: ToolboxSdkVersion.HOST_API_LEVEL

        require(manifestTag.isNotEmpty() && expectedSha.length == 64) {
            "签名清单缺少版本或摘要字段"
        }

        if (expectedId.isNotBlank()) {
            require(manifestId.equals(expectedId.trim(), ignoreCase = true)) {
                "签名清单插件标识 ($manifestId) 与目标 ($expectedId) 不匹配"
            }
        }

        if (expectedTag.isNotBlank()) {
            val normExpected = expectedTag.trim().removePrefix("v").removePrefix("V")
            val normManifest = manifestTag.removePrefix("v").removePrefix("V")
            require(normExpected.equals(normManifest, ignoreCase = true)) {
                "签名清单版本 ($manifestTag) 与目标版本 ($expectedTag) 不匹配"
            }
        }

        if (expectedSize > 0) {
            require(bundleBytes.size.toLong() == expectedSize) {
                "更新包大小校验不匹配（预期 $expectedSize，实际 ${bundleBytes.size}）"
            }
        }

        val actualSha = sha256Hex(bundleBytes)
        require(
            MessageDigest.isEqual(
                actualSha.toByteArray(Charsets.US_ASCII),
                expectedSha.toByteArray(Charsets.US_ASCII),
            ),
        ) {
            "更新包 SHA-256 摘要不匹配，文件可能已被篡改"
        }

        contentValidator?.invoke(bundleBytes)

        VerifiedBundleManifest(
            id = manifestId,
            tag = manifestTag,
            sha256Hex = actualSha,
            sizeBytes = bundleBytes.size.toLong(),
            issuedAt = issuedAt,
            minHostApi = minHostApi,
        )
    }

    /** Signs a raw payload string with an ECDSA P-256 private key and returns Base64 DER signature. */
    fun signPayload(payloadRaw: String, privateKey: PrivateKey): String {
        val signer = Signature.getInstance("SHA256withECDSA")
        signer.initSign(privateKey)
        signer.update(payloadRaw.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(signer.sign())
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b))
        }
        return sb.toString()
    }

    fun isRemoteVersionNewer(current: String, remote: String): Boolean {
        val cParts = current.removePrefix("v").removePrefix("V").split(".", "-").mapNotNull { it.toIntOrNull() }
        val rParts = remote.removePrefix("v").removePrefix("V").split(".", "-").mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(cParts.size, rParts.size)
        for (i in 0 until maxLen) {
            val c = cParts.getOrElse(i) { 0 }
            val r = rParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun JsonObject.stringField(key: String): String =
        this[key]?.jsonPrimitive?.contentOrNull.orEmpty()
}
