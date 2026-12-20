# قواعد R8 لـMyPlyr — تحافظ على الأشياء اللي تحتاجها المكتبات أثناء التشغيل.
# قاعدة عامة: المينيفايق متعمول للمشروع نفسه فقط. أي شيء يعمل بالانعكاس (reflection)
# من مكتبة خارجية لازم يكون موجوداً وقت التشغيل.

# ---------------------------------------------------------------- yt-dlp (يوتيوب-دي-إل)
# يحمّل بايثون/ffmpeg من الـnative libs عبر أسماء أصناف تُبنى ديناميكياً،
# ويستخدم reflection لتحميل كلاسات Python/shared.
-keep class com.yausername.** { *; }
-keep class io.github.junkfood02.youtubedl_android.** { *; }
-keep class java.lang.ProcessBuilder { *; }
-keep class org.apache.commons.** { *; }
# yocto-shared / python loader
-keep,allowobfuscation class com.arthenica.ffmpegkit.** { *; }
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
-dontwarn org.apache.commons.**
-dontwarn com.yausername.**

# ---------------------------------------------------------------- Media3 / ExoPlayer
# يستخدم reflection لتحميل امتدادات الديكودرات والمصادر.
-keep class androidx.media3.** { *; }
-dontwarn androidx.media3.**

# ---------------------------------------------------------------- Google Cast (GMS)
-keep class com.google.android.gms.cast.** { *; }
-dontwarn com.google.android.gms.**
-keep class com.google.android.gms.common.** { *; }

# ---------------------------------------------------------------- JSON / networking
-keep class org.json.** { *; }
-dontwarn okhttp3.**
-dontwarn okio.**

# ---------------------------------------------------------------- نماذج البيانات
# تُقرأ وتُكتب حقولها مباشرة (optString/optLong) وبعضها يُسلسل بالانعكاس.
-keep class com.myplyr.mobile.**.model.** { *; }
-keepclassmembers class com.myplyr.mobile.** {
    public <init>(...);
}

# ---------------------------------------------------------------- واجهات JS / WebView
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# ---------------------------------------------------------------- libtorrent4j (Stremio P2P)
# يستخدم SWIG JNI واستدعاءات أصلية من libtorrent4j.so — يجب حفظ كل الأصناف والدوال.
-keep class org.libtorrent4j.** { *; }
-dontwarn org.libtorrent4j.**

# ---------------------------------------------------------------- Stremio
-keep class com.myplyr.mobile.StremioModels$** { *; }
-keep class com.myplyr.mobile.StremioTorrentStreamer$** { *; }

# ---------------------------------------------------------------- Kotlin metadata
-keepattributes *Annotation*, Signature, InnerClasses, EnclosingMethod, SourceFile, LineNumberTable
-dontwarn kotlin.**
-dontwarn org.jetbrains.**

# ---------------------------------------------------------------- Jetpack Compose & Coroutines
-dontwarn androidx.compose.**
-dontwarn kotlinx.coroutines.**
-dontwarn sun.misc.Unsafe
-dontwarn java.lang.instrument.**
