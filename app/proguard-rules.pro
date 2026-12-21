# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html

# If your project uses WebView with JS, uncomment the following
# and specify the fully qualified class name to the JavaScript interface
# class:
#-keepclassmembers class fqcn.of.javascript.interface.for.webview {
#   public *;
#}

# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable

# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile

# Obsfucation is what proprietary software does to keep the user unaware of it's abuses.
# Also it's easier to fix issues if the stack trace symbols remain unmangled.
-dontobfuscate

# Used reflectively by ScaledPlaybackButton to undo MaterialButtonGroup's temporary width
# mutations before applying playback-specific scaling.
-keepclassmembers class com.google.android.material.button.MaterialButton {
    void recoverOriginalLayoutParams();
}

# Make AGP shut up about classes that aren't even used.
-dontwarn org.bouncycastle.jsse.BCSSLParameters
-dontwarn org.bouncycastle.jsse.BCSSLSocket
-dontwarn org.bouncycastle.jsse.provider.BouncyCastleJsseProvider
-dontwarn org.conscrypt.Conscrypt$Version
-dontwarn org.conscrypt.Conscrypt
-dontwarn org.conscrypt.ConscryptHostnameVerifier
-dontwarn org.openjsse.javax.net.ssl.SSLParameters
-dontwarn org.openjsse.javax.net.ssl.SSLSocket
-dontwarn org.openjsse.net.ssl.OpenJSSE

# Kuromoji finds its dictionary next to its own classes, so they can't be moved or renamed
-keep class com.atilika.kuromoji.** { *; }

# Named by the Retro theme, loaded by reflection
-keep class org.oxycblt.auxio.ui.retro.RetroViewInflater { <init>(); }

-keep class org.oxycblt.auxio.ui.SquircleViewInflater { <init>(); }

-keep class org.oxycblt.auxio.ui.SquircleDrawable { <init>(); }

-keep class org.oxycblt.auxio.ui.retro.PixelPanel { <init>(); }
