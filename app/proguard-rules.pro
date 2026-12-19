-keepattributes Signature, InnerClasses, EnclosingMethod, *Annotation*

# Gson TypeToken and @SerializedName fields
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken
-keepclassmembers class * {
    @com.google.gson.annotations.SerializedName <fields>;
}

# App models, network config, backup payloads, and Room entities serialized via Gson
-keep class org.openstream.player.data.network.RemoteAppConfig { *; }
-keep class org.openstream.player.data.network.RemoteMirrorsConfig { *; }
-keep class org.openstream.player.data.network.dto.** { *; }
-keep class org.openstream.player.core.model.** { *; }
-keep class org.openstream.player.data.local.LibraryBackupPayload { *; }
-keep class org.openstream.player.data.local.BackupImportSummary { *; }
-keep class org.openstream.player.data.local.*Entity { *; }
-keep class org.openstream.player.data.local.backup.** { *; }
-keep class org.openstream.player.data.local.HomeSectionId { *; }
-keep class org.openstream.player.data.local.HomeSectionConfig { *; }
-keep class org.openstream.player.data.local.HomeSectionConfigCodec { *; }
-keep class org.openstream.player.data.update.** { *; }

-dontwarn okhttp3.**
-dontwarn retrofit2.**
