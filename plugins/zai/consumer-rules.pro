# Self-contained R8 rules owned by :plugins:zai (system component & Shizuku rules live in :platform:shell-components)
-keep,includedescriptorclasses class com.self.zai.model.**$$serializer { *; }
-keepclassmembers class com.self.zai.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.self.zai.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
