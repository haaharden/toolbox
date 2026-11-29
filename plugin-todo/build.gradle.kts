plugins {
  id("toolbox.plugin.android")
}

android {
  namespace = "com.self.phonetodo"
}

dependencies {
  implementation(libs.okhttp)
  implementation(libs.androidx.glance.appwidget)
  implementation(libs.androidx.glance.material3)
}
