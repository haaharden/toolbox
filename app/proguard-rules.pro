# =========================================================================
# Toolbox Host R8 / ProGuard Rules
#
# In Release builds, native plugins (`zai`, `todo`, ...) are loaded dynamically
# from signed `.tbx` DEX bundles via DexClassLoader. All host shared-runtime
# packages exposed to `.tbx` plugins MUST remain un-obfuscated and un-stripped.
# =========================================================================

-keepattributes *Annotation*, InnerClasses, Signature, EnclosingMethod, SourceFile, LineNumberTable
-dontnote kotlinx.serialization.AnnotationsKt

# Toolbox platform SDK, shared UI & shell-components contracts
-keep,includedescriptorclasses class com.self.toolbox.** { *; }

# Kotlin standard library, coroutines & serialization runtime
-keep,includedescriptorclasses class kotlin.** { *; }
-keep,includedescriptorclasses class kotlinx.coroutines.** { *; }
-keep,includedescriptorclasses class kotlinx.serialization.** { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Jetpack Compose shared runtime (keep Rounded icon sets; shrink unused Filled/Outlined/Sharp/TwoTone)
-keep,includedescriptorclasses class !androidx.compose.material.icons.**, androidx.compose.** { *; }
-keep,includedescriptorclasses class androidx.compose.material.icons.Icons** { *; }
-keep,includedescriptorclasses class androidx.compose.material.icons.rounded.** { *; }
-keep,includedescriptorclasses class androidx.compose.material.icons.automirrored.rounded.** { *; }

# AndroidX shared runtime libraries used by native plugins
-keep,includedescriptorclasses class androidx.core.** { *; }
-keep,includedescriptorclasses class androidx.activity.** { *; }
-keep,includedescriptorclasses class androidx.lifecycle.** { *; }
-keep,includedescriptorclasses class androidx.savedstate.** { *; }
-keep,includedescriptorclasses class androidx.collection.** { *; }
-keep,includedescriptorclasses class androidx.webkit.** { *; }
-keep,includedescriptorclasses class androidx.browser.** { *; }
-keep,includedescriptorclasses class androidx.annotation.** { *; }

# Networking runtime shared by plugins
-keep,includedescriptorclasses class okhttp3.** { *; }
-keep,includedescriptorclasses class okio.** { *; }

# Suppress harmless optional platform/test/desktop references inside kept runtimes
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn java.lang.invoke.StringConcatFactory
-dontwarn javax.annotation.**
-dontwarn sun.misc.Unsafe
-dontwarn kotlin.reflect.jvm.**
-dontwarn kotlinx.coroutines.debug.**
-dontwarn androidx.**
