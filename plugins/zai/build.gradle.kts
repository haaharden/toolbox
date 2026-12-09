plugins {
  id("toolbox.plugin.android")
}

android {
  namespace = "com.self.zai"
  defaultConfig {
    buildConfigField("String", "PLUGIN_VERSION", "\"1.0.2\"")
  }
}

dependencies {
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.browser)
  implementation(libs.okhttp)

  testImplementation("org.json:json:20240303")
  testImplementation("org.mockito:mockito-core:5.14.2")
}
