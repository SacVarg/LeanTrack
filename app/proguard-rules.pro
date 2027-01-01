# LeanTrack ProGuard / R8 rules

# Keep kotlinx.serialization generated serializers and models used for
# preferences, backup files and provider payloads.
-keepattributes *Annotation*, InnerClasses, Signature, Exceptions
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.sacvarg.leantrack.**$$serializer { *; }
-keepclassmembers class com.sacvarg.leantrack.** {
    *** Companion;
}
-keepclasseswithmembers class com.sacvarg.leantrack.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room
-keep class * extends androidx.room.RoomDatabase { *; }
-keep @androidx.room.Entity class * { *; }

# ML Kit
-keep class com.google.mlkit.** { *; }
-dontwarn com.google.mlkit.**

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# WorkManager worker is instantiated reflectively through the default factory.
-keep class com.sacvarg.leantrack.data.work.** { *; }
