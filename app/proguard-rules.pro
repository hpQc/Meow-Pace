# Keep the JNI bridge class and its native methods (see 老文档 P13).
-keep class com.infinite.progress.rust.NativeBridge { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}
# kotlinx.serialization models are reflected by generated serializers; keep model package.
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keep,includedescriptorclasses class com.infinite.progress.data.model.**$$serializer { *; }
-keepclassmembers class com.infinite.progress.data.model.** {
    *** Companion;
}
-keepclasseswithmembers class com.infinite.progress.data.model.** {
    kotlinx.serialization.KSerializer serializer(...);
}
