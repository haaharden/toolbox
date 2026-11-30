import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val keystorePropsFile = rootProject.file("keystore/keystore.properties")
val keystoreProps = Properties().apply {
  if (keystorePropsFile.exists()) {
    keystorePropsFile.inputStream().use { load(it) }
  }
}

android {
  namespace = "com.self.toolbox"
  compileSdk = 36

  defaultConfig {
    applicationId = "com.self.zai"
    minSdk = 29
    targetSdk = 35
    versionCode = rootProject.extra["toolboxVersionCode"] as Int
    versionName = rootProject.extra["toolboxVersionName"] as String
  }

  signingConfigs {
    create("release") {
      if (keystorePropsFile.exists()) {
        storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
        storePassword = keystoreProps.getProperty("storePassword")
        keyAlias = keystoreProps.getProperty("keyAlias")
        keyPassword = keystoreProps.getProperty("keyPassword")
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = true
      if (keystorePropsFile.exists()) {
        signingConfig = signingConfigs.getByName("release")
      }
      proguardFiles(
        getDefaultProguardFile("proguard-android-optimize.txt"),
        "proguard-rules.pro",
      )
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }

  testOptions {
    unitTests.isReturnDefaultValues = true
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  implementation(project(":platform:sdk"))
  implementation(project(":platform:ui"))
  implementation(project(":platform:shell-components"))

  // Debug links plugins statically for rapid IDE iteration; Release loads signed `.tbx` DEX
  // bundles dynamically via NativePluginManager (with baseline `.tbx` seeded from APK assets).
  debugImplementation(project(":plugins:zai"))
  debugImplementation(project(":plugins:todo"))

  // Host shared runtime provided to all dynamically loaded `.tbx` native plugins
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.browser)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)
  debugImplementation(libs.androidx.compose.ui.tooling)

  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)

  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}

abstract class PrepareBaselinePluginsTask : DefaultTask() {
  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val zaiPluginDir: DirectoryProperty

  @get:InputFiles
  @get:PathSensitive(PathSensitivity.RELATIVE)
  abstract val todoPluginDir: DirectoryProperty

  @get:OutputDirectory
  abstract val outputDir: DirectoryProperty

  @TaskAction
  fun copyBaselines() {
    val out = outputDir.get().asFile.resolve("baseline_plugins").apply {
      deleteRecursively()
      mkdirs()
    }
    listOf(
      zaiPluginDir.get().asFile to listOf("zai.tbx", "zai.tbx.manifest.json"),
      todoPluginDir.get().asFile to listOf("todo.tbx", "todo.tbx.manifest.json"),
    ).forEach { (dir, names) ->
      names.forEach { name ->
        val src = dir.resolve(name)
        require(src.isFile) { "Missing packaged plugin artifact: ${src.absolutePath}" }
        src.copyTo(out.resolve(name), overwrite = true)
      }
    }
  }
}

val prepareBaselinePlugins = tasks.register<PrepareBaselinePluginsTask>("prepareBaselinePlugins") {
  group = "toolbox"
  description = "Bundles signed baseline .tbx native plugins into Release APK assets."
  dependsOn(":plugins:zai:packagePlugin", ":plugins:todo:packagePlugin")
  zaiPluginDir.set(project(":plugins:zai").layout.buildDirectory.dir("outputs/plugin"))
  todoPluginDir.set(project(":plugins:todo").layout.buildDirectory.dir("outputs/plugin"))
}

androidComponents {
  onVariants(selector().withBuildType("release")) { variant ->
    variant.sources.assets?.addGeneratedSourceDirectory(
      prepareBaselinePlugins,
      PrepareBaselinePluginsTask::outputDir,
    )
  }
}
