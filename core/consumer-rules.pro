# Keep Room entities, DAOs, and database classes
-keep class * extends androidx.room.RoomDatabase
-keep @androidx.room.Entity class *
-keep class com.tvwebdav.player.data.local.** { *; }
-dontwarn androidx.room.paging.**

# CRITICAL: Media3 DefaultRenderersFactory loads Jellyfin FFmpeg decoder via reflection & JNI
-keep class org.jellyfin.media3.decoder.ffmpeg.** { *; }
-keep class androidx.media3.decoder.** { *; }
-dontwarn org.jellyfin.**

# Keep Media3 extractors, renderers, and session components loaded reflectively
-keep class androidx.media3.exoplayer.** { *; }
-keep class androidx.media3.extractor.** { *; }
-keep class androidx.media3.session.** { *; }
-dontwarn androidx.media3.**

# OkHttp / Okio / Coil 3
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn coil3.**
-dontwarn org.codehaus.mojo.animal_sniffer.**
-dontwarn javax.annotation.**
