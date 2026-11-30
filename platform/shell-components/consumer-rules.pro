# Host-owned system component stubs, Glance widget, and Shizuku UserService
-keep class com.self.toolbox.shellcomponents.** { *; }

# Keep Zai manifest-declared system entrypoints & Shizuku UserService
-keep class com.self.zai.shell.** { *; }
-keep class rikka.shizuku.** { *; }
-dontwarn rikka.shizuku.**
-keep class com.self.zai.phone.ZaiAccessibilityService { *; }
-keep class com.self.zai.service.ZaiAgentService { *; }
-keep class com.self.zai.assistant.** { *; }

# Keep Todo manifest-declared system entrypoints & Glance widget
-keep class com.self.phonetodo.widget.** { *; }
-keep class com.self.phonetodo.reminder.ReminderReceiver { *; }
-keep class com.self.phonetodo.reminder.StrongAlertActivity { *; }
-keep class com.self.phonetodo.service.BootReceiver { *; }
-keep class com.self.phonetodo.service.PhoneTodoForegroundService { *; }
-keep class androidx.glance.** { *; }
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
    public <init>(...);
}
-keep class * extends androidx.startup.Initializer {
    public <init>(...);
}
