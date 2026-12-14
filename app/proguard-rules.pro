# PèpTV — règ R8
# Fonksyon sit la rele nan WebView (window.PepApp.*): yo pa dwe chanje non.
-keepattributes JavascriptInterface,*Annotation*,SourceFile,LineNumberTable
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.peptv.app.** { *; }
-renamesourcefileattribute SourceFile
