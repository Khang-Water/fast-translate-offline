# Add project specific ProGuard rules here.

# Software AEC JNI bridge. Keep method names stable for native lookup in minified release builds.
-keep class com.example.translationapp.audio.EchoCanceller { *; }
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# Keep rules for native (JNI) + reflection-heavy libs. R8 minify is enabled in
# the release build; these libs are accessed across the JNI boundary or via
# reflection, so they must not be renamed/stripped or the app crashes at runtime.
# ---------------------------------------------------------------------------

# ONNX Runtime — JNI native methods + callback classes
-keep class ai.onnxruntime.** { *; }
-dontwarn ai.onnxruntime.**

# sherpa-onnx — JNI bindings (ASR + TTS engines)
-keep class com.k2fsa.sherpa.** { *; }
-keepclasseswithmembernames class com.k2fsa.sherpa.** {
    native <methods>;
}
-dontwarn com.k2fsa.sherpa.**

# Any JNI native method anywhere
-keepclasseswithmembernames class * {
    native <methods>;
}
