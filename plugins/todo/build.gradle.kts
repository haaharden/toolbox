plugins {
  id("toolbox.plugin.android")
}

android {
  namespace = "com.self.phonetodo"
  defaultConfig {
    buildConfigField("String", "PLUGIN_VERSION", "\"1.3.2\"")
  }
}

dependencies {
  implementation(libs.okhttp)
  implementation("com.google.code.gson:gson:2.11.0")
}

tasks.withType<Test>().configureEach {
  inputs.dir(layout.projectDirectory.dir("contract/golden")).withPathSensitivity(PathSensitivity.RELATIVE)
}
