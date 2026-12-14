# R8 / ProGuard Hardening & Obfuscation Rules
-repackageclasses 'o'
-allowaccessmodification
-optimizationpasses 5

# Strip all android.util.Log calls in release builds to prevent secret/data leakage
-assumenosideeffects class android.util.Log {
    public static boolean isLoggable(java.lang.String, int);
    public static int v(...);
    public static int i(...);
    public static int w(...);
    public static int d(...);
    public static int e(...);
    public static int wtf(...);
}

# Keep Kotlin Serialization classes and serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt

-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.example.voiceassistant.data.repository.**$$serializer { *; }
-keepclassmembers class com.example.voiceassistant.data.repository.** {
    *** Companion;
}

# Security-Crypto / Tink
-dontwarn com.google.crypto.tink.**
-keepclassmembers class * extends com.google.crypto.tink.shaded.protobuf.GeneratedMessageLite { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
