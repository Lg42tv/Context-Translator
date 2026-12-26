# OkHttp optional TLS providers / annotations that are not on Android
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
-dontwarn okhttp3.internal.platform.**
-dontwarn javax.annotation.**
-dontwarn org.jspecify.annotations.**
-dontwarn com.google.errorprone.annotations.**
-dontwarn com.google.re2j.**

# The hidden Google page calls these (GoogleImage.kt); R8 must not rename or remove them.
-keepclassmembers class app.contexttranslator.GoogleImageTranslator$Bridge {
    @android.webkit.JavascriptInterface <methods>;
}
