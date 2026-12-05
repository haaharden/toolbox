import com.android.build.api.dsl.LibraryExtension
import org.gradle.api.JavaVersion
import org.gradle.api.Plugin
import org.gradle.api.Project
import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.api.attributes.Attribute
import org.gradle.api.provider.Property
import org.gradle.kotlin.dsl.configure
import org.gradle.kotlin.dsl.create
import org.gradle.kotlin.dsl.dependencies
import org.gradle.kotlin.dsl.getByType
import org.gradle.kotlin.dsl.project
import org.gradle.kotlin.dsl.register
import java.io.File
import java.util.Properties

interface ToolboxPluginExtension {
  val id: Property<String>
  val name: Property<String>
  val version: Property<String>
  val entryClass: Property<String>
  val minHostApi: Property<Int>
  val githubRepo: Property<String>
}

/**
 * Convention plugin (`id("toolbox.plugin.android")`) eliminating Gradle boilerplate for every
 * native Toolbox plugin and registering the `packagePlugin` task to build signed `.tbx` bundles.
 */
class ToolboxPluginAndroidConvention : Plugin<Project> {
  override fun apply(target: Project) = with(target) {
    pluginManager.apply("com.android.library")
    pluginManager.apply("org.jetbrains.kotlin.plugin.compose")
    pluginManager.apply("org.jetbrains.kotlin.plugin.serialization")

    val pluginExt = extensions.create<ToolboxPluginExtension>("toolboxPlugin").apply {
      id.convention(target.name)
      name.convention(target.name)
      version.convention("1.0.0")
      entryClass.convention("")
      minHostApi.convention(1)
      githubRepo.convention("")
    }

    val libs = extensions.getByType<VersionCatalogsExtension>().named("libs")
    val vCode = rootProject.extensions.extraProperties["toolboxVersionCode"] as Int
    val hostVName = rootProject.extensions.extraProperties["toolboxVersionName"] as String

    extensions.configure<LibraryExtension> {
      compileSdk = 36

      defaultConfig {
        minSdk = 29
        buildConfigField("int", "VERSION_CODE", "$vCode")
        buildConfigField("String", "VERSION_NAME", "\"$hostVName\"")
        val consumerPro = file("consumer-rules.pro")
        if (consumerPro.exists()) {
          consumerProguardFiles(consumerPro)
        }
      }

      compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
      }

      buildFeatures {
        compose = true
        buildConfig = true
        shaders = false
      }
    }

    val pluginBundled = configurations.create("pluginBundled") {
      description = "Pure Kotlin/Java third-party libraries bundled into this plugin's .tbx DEX (host shared runtimes are stripped automatically)."
      isCanBeConsumed = false
      isCanBeResolved = true
    }
    configurations.named("implementation").configure {
      extendsFrom(pluginBundled)
    }

    dependencies {
      add("implementation", project(":platform:sdk"))
      add("implementation", project(":platform:ui"))

      val composeBom = platform(libs.findLibrary("androidx-compose-bom").get())
      add("implementation", composeBom)

      add("implementation", libs.findLibrary("androidx-core-ktx").get())
      add("implementation", libs.findLibrary("androidx-lifecycle-runtime-ktx").get())
      add("implementation", libs.findLibrary("androidx-lifecycle-runtime-compose").get())
      add("implementation", libs.findLibrary("androidx-lifecycle-viewmodel-compose").get())
      add("implementation", libs.findLibrary("androidx-activity-compose").get())

      add("implementation", libs.findLibrary("androidx-compose-ui").get())
      add("implementation", libs.findLibrary("androidx-compose-ui-tooling-preview").get())
      add("implementation", libs.findLibrary("androidx-compose-material3").get())
      add("implementation", libs.findLibrary("androidx-compose-material-icons-extended").get())
      add("debugImplementation", libs.findLibrary("androidx-compose-ui-tooling").get())

      add("implementation", libs.findLibrary("kotlinx-serialization-json").get())

      add("testImplementation", libs.findLibrary("junit").get())
      add("testImplementation", libs.findLibrary("kotlinx-coroutines-test").get())
    }

    afterEvaluate {
      extensions.configure<LibraryExtension> {
        defaultConfig {
          buildConfigField("String", "PLUGIN_VERSION", "\"${pluginExt.version.get()}\"")
        }
      }

      val localProps = Properties().apply {
        val f = rootProject.file("local.properties")
        if (f.isFile) f.inputStream().use { load(it) }
      }
      val sdkDirPath = localProps.getProperty("sdk.dir")
        ?: System.getenv("ANDROID_HOME")
        ?: System.getenv("ANDROID_SDK_ROOT")
        ?: ""

      tasks.register<PackageToolboxPluginTask>("packagePlugin") {
        group = "toolbox"
        description = "Compiles, packages, and ECDSA-signs this plugin as a dynamic .tbx bundle."
        dependsOn("bundleLibCompileToJarRelease")

        pluginId.set(pluginExt.id)
        pluginName.set(pluginExt.name)
        pluginVersion.set(pluginExt.version)
        entryClass.set(pluginExt.entryClass)
        minHostApi.set(pluginExt.minHostApi)
        githubRepo.set(pluginExt.githubRepo)

        classesJar.set(
          layout.buildDirectory.file(
            "intermediates/compile_library_classes_jar/release/bundleLibCompileToJarRelease/classes.jar",
          ),
        )
        val releaseCompileCfg = configurations.named("releaseCompileClasspath")
        compileClasspath.from(
          releaseCompileCfg.map { cfg ->
            cfg.incoming.artifactView {
              attributes.attribute(Attribute.of("artifactType", String::class.java), "android-classes-jar")
            }.files
          },
        )
        bundledDependencyJars.from(
          pluginBundled.incoming.artifactView {
            lenient(true)
          }.files.filter { it.isFile && it.extension.equals("jar", ignoreCase = true) },
        )

        val pem = rootProject.file("keystore/pi-hot-signing-private.pem")
        if (pem.isFile) {
          signingPrivateKeyPem.set(pem)
        }
        androidSdkDir.set(sdkDirPath)
        compileSdkVersion.set(36)

        val srcAssets = file("src/main/assets")
        if (srcAssets.isDirectory) {
          assetsDir.set(srcAssets)
        }
        outputDir.set(layout.buildDirectory.dir("outputs/plugin"))
      }
    }
  }
}
