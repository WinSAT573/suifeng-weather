# Weather app slim build.
# R8 shrinking stays ON (it is what removes the huge Glasmio SFCompose
# catalog code), but obfuscation is OFF: 0.1.5 crashed on launch on the
# user's phone and obfuscated names made the cause impossible to pin down
# from outside. Shrinking without renaming keeps the APK small and safe.
-dontobfuscate

# App classes: entry points, reflectively-instantiated widget/worker,
# enums used via valueOf (tile layout persistence), data classes.
-keep class com.winset.weather.** { *; }
-keepclassmembers enum * { public static **[] values(); public static ** valueOf(java.lang.String); }

# Glance / WorkManager entry points are system-instantiated reflectively.
# NOTE: no broad -keep for Glasmio: shrinking must still strip its unused
# SFCompose catalog code, that is the whole point of the slim build.
-keep class * extends androidx.glance.appwidget.GlanceAppWidget { <init>(); }
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
