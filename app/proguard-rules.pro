# =========================================================================
# Toolbox Host R8 / ProGuard Rules (Plugin-specific rules live in each plugin's consumer-rules.pro!)
# =========================================================================

-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.self.toolbox.** { *; }

# Suppress harmless OkHttp optional platform warnings
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
