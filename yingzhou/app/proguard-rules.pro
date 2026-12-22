# 映舟 release R8 规则（2026-12-18 卡顿+包体积施工首启用）。
# 策略（2026-12-22 优化26-A 包体积专项更新）：收缩+优化+限定范围
# 混淆。本 App 反射面极大（Rhino 书源 JS 调 Java、Chaquopy Python
# 桥、jar 猫源外部 dex、libtorrent 反射、WebView JS 桥、Gson
# 模型），自有代码的类名/成员名一旦改名多处静默失效且难查，故
# 自有包（映舟/Archive/书模块/Rhino 模块/猫源 Spider 接口）用
# -keepnames 全保留名字（仍参与收缩删未用代码，只是不改名）；
# 第三方库类名改短名省 dex 字符串池，各库自带 consumer 规则与
# 下面逐项 keep（jsoup/hutool/okhttp/gsy/rhino 等书源 JS 可达面
# 在 archive/proguard-rules.pro 整包保留）兜底反射面。
# 待构建+真机验证重点：书源 JS 规则、jar 猫源、py 源、三内核
# 切换、阅读打开/换源、网盘登录；若出现改名相关静默失效，
# 回退只需在此加回 -dontobfuscate 一行。
-keepnames class dev.yingzhou.app.** { *; }
-keepnames class io.legado.app.** { *; }
-keepnames class me.ag2s.** { *; }
-keepnames class com.script.** { *; }
-keepnames class com.github.catvod.** { *; }
-dontwarn org.slf4j.**
-dontwarn org.checkerframework.**
-dontwarn com.google.errorprone.**
-dontwarn org.jspecify.**
-dontwarn javax.annotation.**

# Gson/反射需要泛型签名与注解
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod

# libtorrent4j：TorrentReflection 用 Class.forName("org.libtorrent4j.*")
# 反射调用 + JNI native 方法，整包保留。
-keep class org.libtorrent4j.** { *; }

# Chaquopy：Python 侧经反射调 Java（com.chaquo.python 桥与映舟
# python 包的入口类），整包保留。
-keep class com.chaquo.python.** { *; }
-keep class dev.yingzhou.app.python.** { *; }

# jar 猫源：外部 dex 的 spider 类实现/调用映舟侧接口与工具类，
# 接口与 jar 包整包保留，避免外部类链接时找不到。
-keep class dev.yingzhou.app.jar.** { *; }
-keep interface dev.yingzhou.app.** { *; }

# WebView JS 桥：@JavascriptInterface 方法由 WebView 反射调用。
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}

# JNI native 方法名与 .so 符号绑定。
-keepclasseswithmembernames class * {
    native <methods>;
}

# Parcelable CREATOR 反射读取。
-keepclassmembers class * implements android.os.Parcelable {
    public static final ** CREATOR;
}

# 枚举 values()/valueOf() 反射与序列化依赖。
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Glide AppGlideModule 由 Glide 反射实例化（Archive 的
# LegadoGlideModule）。
-keep class * extends com.bumptech.glide.module.AppGlideModule {
    <init>();
}

# Gson 模型字段：映舟 data 包与主题清单等靠字段名反序列化，
# 类被引用时字段不删（不混淆下名字本就保留，这里防收缩删字段）。
-keepclassmembers class dev.yingzhou.app.data.** { <fields>; }
-keepclassmembers class dev.yingzhou.app.themes.** { <fields>; }

# 猫源 Node JNI 桥：native 方法名与类名必须原样保留。
-keep class dev.yingzhou.app.catnode.** { *; }

# IJK / MPV 内核：JNI 回调按类名找 Java 方法，整包保留。
-keep class tv.danmaku.ijk.media.player.** { *; }
-keep class dev.jdtech.mpv.** { *; }
