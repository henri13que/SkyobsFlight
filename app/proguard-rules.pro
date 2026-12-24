# SkyObs Android — Release & R8 rules (ready for expanding packageScope to com.skyguard.flight.**)

# Preserve classes and fields annotated with @Keep (data models, backup payloads, wallet items).
-keep @androidx.annotation.Keep class * { *; }
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# Gson generic signatures & type adapters
-keepattributes Signature
-keepattributes *Annotation*
-dontwarn sun.misc.**
-keep class com.google.gson.stream.** { *; }
-keep class * extends com.google.gson.TypeAdapter
-keep class * implements com.google.gson.TypeAdapterFactory
-keep class * implements com.google.gson.JsonSerializer
-keep class * implements com.google.gson.JsonDeserializer

# Retrofit service interfaces (reflection-based proxies)
-keepattributes RuntimeVisibleAnnotations,RuntimeVisibleParameterAnnotations
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep interface com.skyguard.flight.*ApiService { *; }
-keep interface com.skyguard.flight.*Service { *; }
-keep class com.skyguard.flight.OpenMeteoAirQualityService { *; }

# Keep AndroidManifest entrypoints and Glance widgets
-keep public class com.skyguard.flight.MainActivity
-keep public class com.skyguard.flight.SkyGuardWorker
-keep public class com.skyguard.flight.LiveRefreshReceiver
-keep public class com.skyguard.flight.SkyGuardFlightWidget* { *; }
-keep public class com.skyguard.flight.SkyGuardTransferWidget* { *; }
-keep public class com.skyguard.flight.SkyGuardCoverWidget* { *; }

# WorkManager (через App Startup) создаёт свою базу Room рефлексией. Правило самой Room хранит только класс,
# и R8 удаляет конструктор: приложение падает при запуске с NoSuchMethodException: WorkDatabase_Impl.<init>.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
