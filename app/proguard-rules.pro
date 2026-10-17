# TVBox-Peek ProGuard rules
# 保持 Chaquopy 和源引擎相关类不被混淆

# 保持 Kotlin 元数据
-keep class kotlin.Metadata { *; }

# Chaquopy
-keep class com.chaquo.python.** { *; }

# 数据模型（JSON 反序列化用反射）
-keep class com.wuliao.tvboxpeek.model.** { *; }

# Compose 相关
-dontwarn androidx.compose.**
