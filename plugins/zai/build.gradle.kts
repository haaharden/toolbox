plugins {
  id("toolbox.plugin.android")
}

android {
  namespace = "com.self.zai"
}

dependencies {
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.browser)
  implementation(libs.okhttp)
}
