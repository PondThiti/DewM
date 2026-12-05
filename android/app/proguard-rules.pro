# Keep Kotlinx Serialization models & generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.stardewhub.app.data.remote.dto.**$$serializer { *; }
-keepclassmembers class com.stardewhub.app.data.remote.dto.** {
    *** Companion;
}
-keepclasseswithmembers class com.stardewhub.app.data.remote.dto.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Keep Retrofit & OkHttp
-keepattributes Signature, Exceptions
-keepclassmembers,allowshrinking,allowobfuscation interface * {
    @retrofit2.http.* <methods>;
}

# Keep BouncyCastle & apksig classes used via reflection
-dontwarn org.bouncycastle.**
-keep class org.bouncycastle.** { *; }
-dontwarn com.android.apksig.**
-keep class com.android.apksig.** { *; }

# Keep Shizuku IPC bindings
-dontwarn rikka.shizuku.**
-keep class rikka.shizuku.** { *; }
