# Keep Sherpa-ONNX JNI bindings
-keep class com.k2fsa.sherpa.onnx.** { *; }
-keepclassmembers class com.k2fsa.sherpa.onnx.** {
    native <methods>;
}

# Keep classes referenced by JNI from native code
-keepclasseswithmembernames class * {
    native <methods>;
}

# Keep DataStore serialization (if using Proto or custom serializers)
-keep class com.livecaption.app.data.repository.** { *; }

# Kotlin coroutines
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# Preserve generic signatures for Kotlin
-keepattributes Signature
-keepattributes *Annotation*