# Keep TDLib JNI and DTO classes intact under R8
-keep class dev.g000sha256.tdl.** { *; }
-keepclassmembers class dev.g000sha256.tdl.** { *; }
-keep class org.drinkless.tdlib.** { *; }
-keepclassmembers class org.drinkless.tdlib.** { *; }
-dontwarn dev.g000sha256.tdl.**
-dontwarn org.drinkless.tdlib.**

# Keep Room entities, DAOs, and database classes
-keep class com.telesync.wifi.data.db.** { *; }

# Keep WorkManager worker, TileService, and BroadcastReceivers
-keep class com.telesync.wifi.sync.SyncWorker { *; }
-keep class com.telesync.wifi.sync.TeleSyncTileService { *; }
-keep class com.telesync.wifi.sync.SyncNotificationActionReceiver { *; }
-keep class com.telesync.wifi.sync.BootCompletedReceiver { *; }

# Keep Kotlin metadata & coroutines
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
