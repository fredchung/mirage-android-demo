# Keep JNI bridge methods used from C++
-keep class com.example.miragedemo.inference.MirageNativeBridge {
    *;
}

# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedesinking class com.example.miragedemo.model.**$$serializer { *; }
-keepclassmembers class com.example.miragedemo.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.example.miragedemo.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
