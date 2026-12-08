# Keep Kotlinx Serialization generated serializers
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.chira.launch.**$$serializer { *; }
-keepclassmembers class com.chira.launch.** {
    *** Companion;
}
-keepclasseswithmembers class com.chira.launch.** {
    kotlinx.serialization.KSerializer serializer(...);
}
