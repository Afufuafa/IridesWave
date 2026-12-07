# =============================================================================
# IridesWave R8 / ProGuard Keep Rules (0.4.3+)
# =============================================================================

# Preserve source file names and line numbers for readable crash diagnostics (T2)
-keepattributes SourceFile,LineNumberTable,Signature,*Annotation*,InnerClasses,EnclosingMethod

# -----------------------------------------------------------------------------
# 1. IridesWave JNI & Native Engine Bridge
# -----------------------------------------------------------------------------
-keep class com.irideswave.engine.IridesAudioEngine { *; }
-keep class com.irideswave.engine.IridesAudioEngine$* { *; }
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# -----------------------------------------------------------------------------
# 2. Android Audio Plugin (AAP v0.12.2) Host & Plugin Service
# -----------------------------------------------------------------------------
-keep class org.androidaudioplugin.** { *; }
-dontwarn org.androidaudioplugin.**

# -----------------------------------------------------------------------------
# 3. ONNX Runtime Mobile (DiffSinger Neural Vocal Inference)
# -----------------------------------------------------------------------------
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# -----------------------------------------------------------------------------
# 4. OkHttp / Okio / Optional JVM Platform Warnings
# -----------------------------------------------------------------------------
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn javax.annotation.**
-dontwarn java.lang.invoke.**
-dontwarn sun.misc.Unsafe

# -----------------------------------------------------------------------------
# 5. MP3 Encoder (jump3r), Archive Extractors (commons-compress / xz) & ICU4J
# -----------------------------------------------------------------------------
-keep class de.sciss.jump3r.** { *; }
-dontwarn de.sciss.jump3r.**
-keep class org.apache.commons.compress.** { *; }
-dontwarn org.apache.commons.compress.**
-keep class org.apache.commons.io.** { *; }
-dontwarn org.apache.commons.io.**
-keep class org.tukaani.xz.** { *; }
-dontwarn org.tukaani.xz.**
-dontwarn android.icu.**

# -----------------------------------------------------------------------------
# 6. Kotlin Coroutines & Enum Values
# -----------------------------------------------------------------------------
-keepclassmembers class * extends java.lang.Enum {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
