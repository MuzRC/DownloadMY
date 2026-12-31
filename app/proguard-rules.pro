# Peraturan R8 / ProGuard Muktamad untuk DownloadMY

# Kekalkan model data, Room Database, DAO, Entity & TypeConverters
-keep class com.muzrc.downloadmy.data.** { *; }
-keep class com.muzrc.downloadmy.data.DownloadDatabase_Impl { *; }
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keepclassmembers enum com.muzrc.downloadmy.data.DownloadStatus {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Kekalkan model updater & keputusan probe
-keep class com.muzrc.downloadmy.updater.** { *; }
-keep class com.muzrc.downloadmy.core.ProbeResult { *; }

# Kekalkan komponen Android (Service, Receiver, Worker)
-keep class com.muzrc.downloadmy.service.DownloadForegroundService { *; }
-keep class com.muzrc.downloadmy.updater.ApkDownloadService { *; }
-keep class com.muzrc.downloadmy.receiver.DownloadActionReceiver { *; }
-keep class com.muzrc.downloadmy.receiver.BootReceiver { *; }
-keep class com.muzrc.downloadmy.worker.DownloadResumeWorker { *; }

# OkHttp & Okio
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn javax.annotation.**
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**

# Kotlin Coroutines
-keepnames class kotlinx.coroutines.internal.MainDispatcherFactory {}
-keepnames class kotlinx.coroutines.CoroutineExceptionHandler {}
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}

# WorkManager
-keepclassmembers class * extends androidx.work.Worker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}
-keepclassmembers class * extends androidx.work.CoroutineWorker {
    public <init>(android.content.Context, androidx.work.WorkerParameters);
}

# Jangan buang atribut baris untuk diagnosis stacktrace jika berlaku ralat
-keepattributes SourceFile,LineNumberTable
