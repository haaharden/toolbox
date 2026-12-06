plugins {
  id("toolbox.plugin.android")
}

android {
  namespace = "com.self.gkd"
  defaultConfig {
    buildConfigField("String", "PLUGIN_VERSION", "\"1.0.1\"")
  }
}

dependencies {
  implementation(libs.okhttp)
}
