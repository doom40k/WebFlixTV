# Keep TV application & activities
-keep class com.tvwebdav.player.TvWebDavApp { *; }
-keep class com.tvwebdav.player.MainActivity { *; }

# Keep ZXing QR encoder internals
-keep class com.google.zxing.** { *; }
-dontwarn com.google.zxing.**
