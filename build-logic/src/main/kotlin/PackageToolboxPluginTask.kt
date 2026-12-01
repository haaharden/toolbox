import org.gradle.api.DefaultTask
import org.gradle.api.file.ConfigurableFileCollection
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.model.ObjectFactory
import org.gradle.api.provider.Property
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Optional
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.process.ExecOperations
import java.io.File
import java.io.FileOutputStream
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec
import java.time.Instant
import java.util.Base64
import java.util.jar.JarFile
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject

abstract class PackageToolboxPluginTask @Inject constructor(
  private val execOperations: ExecOperations,
  private val objectFactory: ObjectFactory,
) : DefaultTask() {

  @get:Input
  abstract val pluginId: Property<String>

  @get:Input
  abstract val pluginName: Property<String>

  @get:Input
  abstract val pluginVersion: Property<String>

  @get:Input
  abstract val entryClass: Property<String>

  @get:Input
  abstract val minHostApi: Property<Int>

  @get:Input
  abstract val githubRepo: Property<String>

  @get:InputFile
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val classesJar: RegularFileProperty

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val compileClasspath: ConfigurableFileCollection

  @get:Optional
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val bundledDependencyJars: ConfigurableFileCollection

  @get:Optional
  @get:InputFile
  @get:PathSensitive(PathSensitivity.NONE)
  abstract val signingPrivateKeyPem: RegularFileProperty

  @get:Input
  abstract val androidSdkDir: Property<String>

  @get:Input
  abstract val compileSdkVersion: Property<Int>

  @get:Optional
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val assetsDir: DirectoryProperty

  @get:OutputDirectory
  abstract val outputDir: DirectoryProperty

  @TaskAction
  fun packagePlugin() {
    val id = pluginId.get().trim()
    val name = pluginName.get().trim()
    val version = pluginVersion.get().trim()
    val entry = entryClass.get().trim()
    val minApi = minHostApi.get()
    val repo = githubRepo.get().trim()
    val jarFile = classesJar.get().asFile
    require(jarFile.isFile) { "Plugin classes.jar not found: ${jarFile.absolutePath}" }

    // 1. Guardrail: ensure no host shared-runtime classes leaked into the plugin's classes.jar
    val forbiddenPrefixes = listOf(
      "kotlin/",
      "kotlinx/",
      "androidx/",
      "okhttp3/",
      "okio/",
      "com/self/toolbox/",
    )
    val ownClassNames = hashSetOf<String>()
    JarFile(jarFile).use { jf ->
      val classNames = jf.entries().toList()
        .map { it.name }
        .filter { it.endsWith(".class") }
      ownClassNames += classNames
      val leaked = classNames.filter { name -> forbiddenPrefixes.any { p -> name.startsWith(p) } }
      require(leaked.isEmpty()) {
        "Forbidden host shared-runtime classes found inside plugin '$id': ${leaked.take(10)}"
      }
    }

    // 1b. Sanitize optional `pluginBundled` pure Kotlin/Java 3rd-party jars into a clean jar
    //     so plugins can ship independent libraries without modifying the host APK.
    val outRoot = outputDir.get().asFile.apply { mkdirs() }
    val dexWorkDir = File(outRoot, ".dex_work").apply {
      deleteRecursively()
      mkdirs()
    }
    val extraIgnoredPrefixes = forbiddenPrefixes + listOf(
      "org/intellij/lang/annotations/",
      "org/jetbrains/annotations/",
    )
    val sanitizedBundledJar = File(dexWorkDir, "bundled_deps.jar")
    var bundledClassCount = 0
    val bundledJars = bundledDependencyJars.files
      .filter { it.isFile && it.extension.equals("jar", ignoreCase = true) && it.absolutePath != jarFile.absolutePath }
      .sortedBy { it.name }
    if (bundledJars.isNotEmpty()) {
      val seenBundledClasses = hashSetOf<String>().apply { addAll(ownClassNames) }
      ZipOutputStream(FileOutputStream(sanitizedBundledJar)).use { zos ->
        bundledJars.forEach { depJar ->
          JarFile(depJar).use { jf ->
            jf.entries().toList()
              .sortedBy { it.name }
              .forEach { entry ->
                val name = entry.name
                if (entry.isDirectory || !name.endsWith(".class")) return@forEach
                if (name == "module-info.class" || name.startsWith("META-INF/")) return@forEach
                if (extraIgnoredPrefixes.any { p -> name.startsWith(p) }) return@forEach
                if (!seenBundledClasses.add(name)) return@forEach
                val outEntry = ZipEntry(name).apply { time = 0L }
                zos.putNextEntry(outEntry)
                jf.getInputStream(entry).use { it.copyTo(zos) }
                zos.closeEntry()
                bundledClassCount++
              }
          }
        }
      }
    }

    // 2. Locate R8/D8 jar (prefer AGP's bundled R8 matching Kotlin 2.3 metadata, fallback to SDK build-tools)
    val sdkRoot = File(androidSdkDir.get())
    val agpD8Jar = runCatching {
      val cls = Class.forName("com.android.tools.r8.D8")
      val loc = cls.protectionDomain?.codeSource?.location
      loc?.toURI()?.let { File(it) }?.takeIf { it.isFile }
    }.getOrNull()
    val d8Jar = agpD8Jar ?: run {
      val buildToolsRoot = File(sdkRoot, "build-tools")
      val latestBuildTools = buildToolsRoot.listFiles()
        ?.filter { it.isDirectory && File(it, "lib/d8.jar").isFile }
        ?.maxByOrNull { it.name }
        ?: error("Could not locate build-tools/*/lib/d8.jar under ${sdkRoot.absolutePath}")
      File(latestBuildTools, "lib/d8.jar")
    }
    val androidJar = File(sdkRoot, "platforms/android-${compileSdkVersion.get()}/android.jar")
    require(androidJar.isFile) { "android.jar not found at ${androidJar.absolutePath}" }

    // 3. Compile plugin classes.jar (+ optional bundled 3rd-party jars) -> classes*.dex via D8
    val d8Args = mutableListOf(
      "--release",
      "--min-api", "29",
      "--lib", androidJar.absolutePath,
      "--output", dexWorkDir.absolutePath,
    )
    compileClasspath.files
      .filter { it.isFile && (it.extension == "jar" || it.extension == "aar") && it.absolutePath != jarFile.absolutePath }
      .forEach { cp ->
        if (cp.extension == "jar") {
          d8Args += listOf("--classpath", cp.absolutePath)
        }
      }
    d8Args += jarFile.absolutePath
    if (bundledClassCount > 0 && sanitizedBundledJar.isFile) {
      d8Args += sanitizedBundledJar.absolutePath
    }

    execOperations.javaexec {
      classpath = objectFactory.fileCollection().from(d8Jar)
      mainClass.set("com.android.tools.r8.D8")
      args = d8Args
    }.assertNormalExitValue()

    val dexFiles = dexWorkDir.listFiles()
      ?.filter { it.isFile && it.extension == "dex" }
      ?.sortedBy { it.name }
      .orEmpty()
    require(dexFiles.isNotEmpty()) { "D8 produced no .dex files for plugin '$id'" }

    val dexDigest = MessageDigest.getInstance("SHA-256")
    dexFiles.forEach { dexDigest.update(it.readBytes()) }
    val dexSha256 = dexDigest.digest().joinToString("") { "%02x".format(it) }

    // 4. Write plugin.json and assemble deterministic .tbx archive
    val pluginJson = buildString {
      append("{\n")
      append("  \"id\": ").append(jsonString(id)).append(",\n")
      append("  \"name\": ").append(jsonString(name)).append(",\n")
      append("  \"version\": ").append(jsonString(version)).append(",\n")
      append("  \"entryClass\": ").append(jsonString(entry)).append(",\n")
      append("  \"minHostApi\": ").append(minApi).append(",\n")
      append("  \"githubRepo\": ").append(jsonString(repo)).append(",\n")
      append("  \"dexSha256\": ").append(jsonString(dexSha256)).append("\n")
      append("}")
    }

    val versionedTbx = File(outRoot, "$id-$version.tbx")
    val stableTbx = File(outRoot, "$id.tbx")

    ZipOutputStream(FileOutputStream(versionedTbx)).use { zos ->
      fun putBytes(entryPath: String, bytes: ByteArray) {
        val e = ZipEntry(entryPath).apply { time = 0L }
        zos.putNextEntry(e)
        zos.write(bytes)
        zos.closeEntry()
      }

      putBytes("plugin.json", pluginJson.toByteArray(Charsets.UTF_8))
      dexFiles.forEach { dex ->
        putBytes(dex.name, dex.readBytes())
      }

      val aDir = assetsDir.orNull?.asFile
      if (aDir != null && aDir.isDirectory) {
        aDir.walkTopDown()
          .filter { it.isFile }
          .sortedBy { it.relativeTo(aDir).path.replace('\\', '/') }
          .forEach { file ->
            val rel = file.relativeTo(aDir).path.replace('\\', '/')
            putBytes("assets/$rel", file.readBytes())
          }
      }
    }

    val tbxBytes = versionedTbx.readBytes()
    val tbxSha256 = MessageDigest.getInstance("SHA-256").digest(tbxBytes)
      .joinToString("") { "%02x".format(it) }

    // 5. Sign .tbx with ECDSA P-256 private key (matches SignedBundleVerifier in :platform:sdk)
    val pemFile = signingPrivateKeyPem.orNull?.asFile
    require(pemFile != null && pemFile.isFile) {
      "Signing key not found at ${pemFile?.absolutePath}. Required to sign .tbx plugin bundles."
    }
    val privKey = loadPkcs8EcPrivateKey(pemFile)
    val payloadJson = buildString {
      append("{")
      append("\"id\":").append(jsonString(id)).append(",")
      append("\"tag\":").append(jsonString(version)).append(",")
      append("\"sha256\":").append(jsonString(tbxSha256)).append(",")
      append("\"size\":").append(tbxBytes.size.toLong()).append(",")
      append("\"minHostApi\":").append(minApi).append(",")
      append("\"issuedAt\":").append(jsonString(Instant.now().toString()))
      append("}")
    }
    val signer = Signature.getInstance("SHA256withECDSA")
    signer.initSign(privKey)
    signer.update(payloadJson.toByteArray(Charsets.UTF_8))
    val sigB64 = Base64.getEncoder().encodeToString(signer.sign())

    val manifestEnvelope = buildString {
      append("{\n")
      append("  \"payload\": ").append(jsonString(payloadJson)).append(",\n")
      append("  \"signature\": ").append(jsonString(sigB64)).append("\n")
      append("}")
    }

    val versionedManifest = File(outRoot, "$id-$version.tbx.manifest.json")
    val stableManifest = File(outRoot, "$id.tbx.manifest.json")
    versionedManifest.writeText(manifestEnvelope, Charsets.UTF_8)

    versionedTbx.copyTo(stableTbx, overwrite = true)
    versionedManifest.copyTo(stableManifest, overwrite = true)
    dexWorkDir.deleteRecursively()

    logger.lifecycle(
      "Packaged & signed Toolbox plugin '$id' v$version (${tbxBytes.size / 1024} KB, ${dexFiles.size} dex) -> ${versionedTbx.name}",
    )
  }

  private fun loadPkcs8EcPrivateKey(pemFile: File) = run {
    val cleanB64 = pemFile.readText(Charsets.UTF_8)
      .lines()
      .filterNot { it.trim().startsWith("-----") }
      .joinToString("")
      .trim()
    val der = Base64.getDecoder().decode(cleanB64)
    KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(der))
  }

  private fun jsonString(value: String): String = buildString {
    append('"')
    for (ch in value) {
      when (ch) {
        '\\' -> append("\\\\")
        '"' -> append("\\\"")
        '\n' -> append("\\n")
        '\r' -> append("\\r")
        '\t' -> append("\\t")
        else -> append(ch)
      }
    }
    append('"')
  }
}
