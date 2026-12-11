plugins { id("toolbox.plugin.android") }
android { namespace = "com.self.reader" }
dependencies {
  implementation(libs.okhttp)
  implementation("com.google.android.gms:play-services-auth:21.4.0")
}
