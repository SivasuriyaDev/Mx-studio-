# Keep kotlinx serialization and annotations
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod
-keep class kotlinx.serialization.** { *; }
-keepclassmembers class kotlinx.serialization.json.** {
    *** Companion;
}
-keepclasseswithmembers class kotlinx.serialization.json.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class com.mxstudio.player.model.** { *; }
-keep,includedescriptorclasses class com.mxstudio.player.data.** { *; }

# Keep libtorrent4j & SWIG JNI bindings intact under R8
-keep class org.libtorrent4j.** { *; }
-keep interface org.libtorrent4j.** { *; }
-keepclasseswithmembernames class org.libtorrent4j.** {
    native <methods>;
}
-dontwarn org.libtorrent4j.**

# Keep Media3 / ExoPlayer & OkHttp & Jsoup essentials
-keep class androidx.media3.** { *; }
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer {
    <init>(...);
}
-keep class androidx.media3.decoder.ffmpeg.FfmpegLibrary {
    native <methods>;
}
-keep class androidx.media3.decoder.ffmpeg.FfmpegAudioDecoder { *; }
-dontwarn androidx.media3.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn org.jsoup.**
