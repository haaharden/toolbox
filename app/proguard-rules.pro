# =========================================================================
# Toolbox Unified R8 / ProGuard Rules (:app + :plugin-zai + :plugin-todo)
# =========================================================================

# Keep Shizuku UserService and AIDL interfaces (:plugin-zai)
-keep class com.self.zai.shell.** { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**

# Keep AccessibilityService, foreground service, and system assistant entrypoints (:plugin-zai)
-keep class com.self.zai.phone.ZaiAccessibilityService { *; }
-keep class com.self.zai.service.ZaiAgentService { *; }
-keep class com.self.zai.assistant.** { *; }

# Keep kotlinx.serialization models, enums & generated serializers across all modules
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.self.zai.model.**$$serializer { *; }
-keepclassmembers class com.self.zai.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.self.zai.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.self.phonetodo.model.** { *; }
-keep,includedescriptorclasses class com.self.toolbox.** { *; }

# Keep Room / WorkManager / Glance reflective constructors (critical for AGP 9 R8 full mode)
-keep class * extends androidx.room.RoomDatabase {
    <init>(...);
}
-keep class * extends androidx.room.RoomDatabase { *; }
-keep class androidx.work.impl.WorkDatabase_Impl {
    <init>(...);
}
-keep class * extends androidx.work.ListenableWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keep class * extends androidx.work.InputMerger {
    <init>(...);
}
-keep class * extends androidx.startup.Initializer {
    <init>(...);
}

# Keep Glance widget, BroadcastReceivers, and Services (:plugin-todo)
-keep class com.self.phonetodo.widget.** { *; }
-keep class com.self.phonetodo.reminder.** { *; }
-keep class com.self.phonetodo.service.** { *; }
-keep class androidx.glance.** { *; }

# Suppress harmless OkHttp optional platform warnings
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
