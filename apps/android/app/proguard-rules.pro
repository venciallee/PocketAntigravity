# ==============================================================================
# Pocket AGY (PocketAntigravity) — Android R8 / ProGuard Release Rules
# ==============================================================================

# Preserve source file names and line numbers for readable Play Console stack traces
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Preserve Kotlin metadata, annotations, and serialization signatures
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod,RuntimeVisibleAnnotations

# ------------------------------------------------------------------------------
# kotlinx.serialization & Shared KMP Models (`:shared:core-model`, `:shared:core-protocol`)
# ------------------------------------------------------------------------------
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class dev.antigravity.shared.model.**$$serializer { *; }
-keepclassmembers class dev.antigravity.shared.model.** {
    *** Companion;
}
-keepclasseswithmembers class dev.antigravity.shared.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
# Keep resilient enums & valueOf/values reflection used across serialization and UI state
-keepclassmembers enum dev.antigravity.shared.model.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepclassmembers enum dev.antigravity.shared.protocol.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# ------------------------------------------------------------------------------
# Android Manifest Components, Glance Widgets, Foreground Service & Biometric Trampoline
# ------------------------------------------------------------------------------
-keep class dev.antigravity.android.AntigravityApplication { *; }
-keep class dev.antigravity.android.MainActivity { *; }
-keep class dev.antigravity.android.ui.liveprogress.BiometricApprovalTrampolineActivity { *; }
-keep class dev.antigravity.android.ui.liveprogress.AgentProgressForegroundService { *; }
-keep class dev.antigravity.android.ui.liveprogress.LiveProgressActionReceiver { *; }
-keep class dev.antigravity.android.ui.liveprogress.AntigravityAgentsGlanceReceiver { *; }
-keep class dev.antigravity.android.ui.liveprogress.AntigravityAgentsGlanceWidget { *; }

# ------------------------------------------------------------------------------
# Ktor 3 + OkHttp + Okio + Coroutines (Suppress optional JVM-only platform warnings)
# ------------------------------------------------------------------------------
-dontwarn io.ktor.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn org.slf4j.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn java.lang.instrument.**
-dontwarn sun.misc.Unsafe

# ------------------------------------------------------------------------------
# Tink Android Crypto (`AndroidSecretStore`)
# ------------------------------------------------------------------------------
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite {
    <fields>;
}
-dontwarn com.google.crypto.tink.**

# ------------------------------------------------------------------------------
# ML Kit Barcode Scanning & CameraX
# ------------------------------------------------------------------------------
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**
-dontwarn com.google.android.gms.**
-dontwarn androidx.camera.**

# ------------------------------------------------------------------------------
# AndroidX Biometric & Jetpack Glance
# ------------------------------------------------------------------------------
-keep class androidx.biometric.** { *; }
-keep class androidx.glance.** { *; }
-dontwarn androidx.glance.**
