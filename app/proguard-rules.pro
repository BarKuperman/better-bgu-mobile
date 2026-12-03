# Keep kotlinx.serialization classes & serializers
-keepattributes *Annotation*, InnerClasses, Signature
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

# Keep WorkManager CoroutineWorkers instantiated by reflection
-keep class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Keep Room database implementations & entities
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn org.jsoup.**
