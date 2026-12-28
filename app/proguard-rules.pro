# Debug 构建不做混淆；release 占位规则保留默认。
# WebView 与 JS 桥接类不加混淆，避免 JS 调用被裁剪。
-keepclassmembers class com.viddatv.ranking.MainActivity$TVBridge {
    @android.webkit.JavascriptInterface <methods>;
}
-keep class com.viddatv.ranking.** { *; }
