# Self-contained R8 rules owned by :plugin-zai
-keep class com.self.zai.shell.** { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# Keep AccessibilityService, foreground service, and system assistant entrypoints
-keep class com.self.zai.phone.ZaiAccessibilityService { *; }
-keep class com.self.zai.service.ZaiAgentService { *; }
-keep class com.self.zai.assistant.** { *; }

# Keep kotlinx.serialization generated serializers for Zai models
-keep,includedescriptorclasses class com.self.zai.model.**$$serializer { *; }
-keepclassmembers class com.self.zai.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.self.zai.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
