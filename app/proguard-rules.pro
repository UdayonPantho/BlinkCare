# ProGuard / R8 rules for BlinkCare

# Preserve app components, models, and domain classes
-keep class com.blinkcare.app.BlinkCareApp { *; }
-keep class com.blinkcare.app.MainActivity { *; }
-keep class com.blinkcare.app.service.** { *; }
-keep class com.blinkcare.app.model.** { *; }

# Keep Google ML Kit Face Detection JNI & vision classes
-keep class com.google.mlkit.vision.face.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_face.** { *; }
-dontwarn com.google.android.gms.**
-dontwarn com.google.mlkit.**

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-dontwarn kotlinx.coroutines.**
