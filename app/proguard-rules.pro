# Kotlinx Serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.AnnotationsKt
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.deathknell.vellumnovel.**$$serializer { *; }
-keepclassmembers class com.deathknell.vellumnovel.** {
    *** Companion;
}
-keepclasseswithmembers class com.deathknell.vellumnovel.** {
    kotlinx.serialization.KSerializer serializer(...);
}

# Room
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-dontwarn androidx.room.paging.**
-keepclassmembers class com.deathknell.vellumnovel.data.local.** { *; }

# OkHttp
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-keepnames class okhttp3.internal.publicsuffix.PublicSuffixDatabase

# Jsoup
-keep class org.jsoup.nodes.** { *; }
-dontwarn org.jsoup.**

# Coil
-dontwarn coil.**
-keep class coil.util.** { *; }

# Coroutines
-dontwarn kotlinx.coroutines.**

# The script engine for added plugins looks these up by name. Its own rules keep the rest.
-keep class kotlin.Unit { *; }
