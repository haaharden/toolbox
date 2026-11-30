package com.self.zai.update

import com.self.toolbox.pluginapi.SignedBundleVerifier

data class VerifiedPiManifest(
    val tag: String,
    val sha256Hex: String,
    val sizeBytes: Long,
    val issuedAt: String,
)

/**
 * Cryptographic verifier for hot-updated Pi JS kernels (`zai-pi-host.js`).
 * Delegates core ECDSA P-256 + SHA-256 verification to `:core-plugin-api`'s [SignedBundleVerifier]
 * and enforces Zai-specific host bridge invariants.
 */
object PiHotUpdateVerifier {

    const val MANIFEST_ASSET_NAME = "zai-pi-host.manifest.json"
    const val DEFAULT_PUBLIC_KEY_SPKI_B64 = SignedBundleVerifier.DEFAULT_PUBLIC_KEY_SPKI_B64

    fun verifyBundle(
        manifestJson: String,
        bundleBytes: ByteArray,
        expectedTag: String,
        publicKeySpkiBase64: String = DEFAULT_PUBLIC_KEY_SPKI_B64,
    ): Result<VerifiedPiManifest> = SignedBundleVerifier.verifyBundle(
        manifestJson = manifestJson,
        bundleBytes = bundleBytes,
        expectedTag = expectedTag,
        minSizeBytes = 10_001L,
        publicKeySpkiBase64 = publicKeySpkiBase64,
        contentValidator = { bytes ->
            val textSample = String(bytes, Charsets.UTF_8)
            require(textSample.contains("ZaiHost") && textSample.contains("ZaiBridge")) {
                "Pi 内核结构校验失败：缺少宿主桥接入口"
            }
        },
    ).map { verified ->
        VerifiedPiManifest(
            tag = verified.tag,
            sha256Hex = verified.sha256Hex,
            sizeBytes = verified.sizeBytes,
            issuedAt = verified.issuedAt,
        )
    }

    fun sha256Hex(bytes: ByteArray): String = SignedBundleVerifier.sha256Hex(bytes)
}
