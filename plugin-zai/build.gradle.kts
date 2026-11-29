plugins {
  id("toolbox.plugin.android")
}

android {
  namespace = "com.self.zai"

  buildFeatures {
    aidl = true
  }
}

dependencies {
  implementation(libs.androidx.webkit)
  implementation(libs.androidx.browser)
  implementation(libs.okhttp)
  implementation(libs.shizuku.api)
  implementation(libs.shizuku.provider)
}
