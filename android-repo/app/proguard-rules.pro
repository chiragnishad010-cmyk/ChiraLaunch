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

# Keep JNI bridge classes & callbacks expected by libpojavexec.so / libexithook.so
-keep class com.oracle.dalvik.** { *; }
-keep class net.kdt.pojavlaunch.** { *; }
-keep class org.lwjgl.glfw.** { *; }
-keepclassmembers class * {
    @dalvik.annotation.optimization.CriticalNative <methods>;
}

