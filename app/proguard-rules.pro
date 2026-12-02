# Keep kotlinx.serialization classes
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.betterbgu.app.**$$serializer { *; }
-keepclassmembers class com.betterbgu.app.** {
    *** Companion;
}
-keepclasseswithmembers class com.betterbgu.app.** {
    kotlinx.serialization.KSerializer serializer(...);
}
