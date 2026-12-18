# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-dontnote kotlinx.serialization.**
-keepclassmembers @kotlinx.serialization.Serializable class ** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }
# Jsoup optional deps
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.re2j.**
# Room databases (WorkManager's WorkDatabase) are created reflectively via their no-arg constructor.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
# Workers are instantiated reflectively by WorkManager.
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
