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
# 猫源契约类（Spider/SpiderApi/SpiderDebug，包名 com.github.catvod.crawler）
# 必须 -keep 而非 -keepnames（2026-12-23 路4 包体积审计修正）：
# keepnames 只保名字、仍允许收缩，Spider 上只被外部 jar 子类调用/
# 覆写、宿主静态代码不引用的方法（如 multiReq/webParse/proxyUrl
# 重载）会被 R8 删掉，jar 猫源运行时 NoSuchMethodError。类只有
# 3 个，整包 keep 的体积代价可忽略。回退：改回 -keepnames 一行
# （不建议，会重开上述收缩洞）。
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

# jar 猫源：外部 dex 的 spider 类继承 com.github.catvod.crawler.Spider
# （上方整包 keep），并直接链接宿主提供的第三方库类。okhttp3/okio/
# org.jsoup 已在 archive/proguard-rules.pro 整包 keep；Gson 此前无
# 整包规则（只有 Gson 自带 consumer 规则，允许改名/收缩），而 jar
# spider 普遍直接 new Gson()/JsonParser 解析——类名被改或未被宿主
# 静态引用的方法被删，猫源在 release 包里整批链接失败。补整包
# keep（2026-12-23 路4）。回退：删下面 gson 一行（不建议）。
# 风险标注：其余第三方库（gsy/tm4e/joni/jsonpath/hutool 等）不收窄
# 也不放行改名——书源 JS 经 Rhino 可按全限定名访问几乎任意 Java
# 类（RhinoClassShutter 只拦黑名单），收缩/改名都可能静默打断
# 存量书源；收益未经 release 构建实测，不拿兼容面换估算体积。
-keep class dev.yingzhou.app.jar.** { *; }
-keep class com.github.catvod.** { *; }
-keep class com.google.gson.** { *; }
# 原 `-keep interface dev.yingzhou.app.** { *; }` 已删（2026-12-23
# 路4 keep 面收窄）：全仓接口均为内部 sealed/fun 接口（约 27 个），
# 外部 jar 实现的是 catvod Spider 类而非映舟接口，插件 JS 的
# ClassShutter 全拒、py 桥入口在 python 包（上方整包 keep）；
# 接口名仍由顶部 -keepnames 保留，只是未被引用的接口成员可被
# 收缩。回退：加回该行。回归验证：jar 猫源导入+播放、py 源、
# 书源 JS 规则各跑一遍（release 包）。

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
