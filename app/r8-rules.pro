# R8 rules for release builds (app/proguard-rules.pro is gitignored, so these live here).

# Readable stack traces from the mapping file Play Console receives with each bundle.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# WorkManager stores the class name of each queued job in its database and recreates the worker
# from that name. Renaming a worker would silently break jobs queued by the previous version,
# including the self-rescheduling automatic backups and scheduled messages.
-keep class * extends androidx.work.ListenableWorker

# The SMS/MMS library is reflection-heavy and ships no rules of its own. Its classes do the actual
# sending and receiving, so they are kept as they are rather than shrunk or renamed.
-keep class com.klinker.** { *; }
-keep class com.android.mms.** { *; }
-keep class com.google.android.mms.** { *; }
-dontwarn com.klinker.**
-dontwarn com.android.mms.**
-dontwarn com.google.android.mms.**
