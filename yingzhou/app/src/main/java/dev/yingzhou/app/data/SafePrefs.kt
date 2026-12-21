package dev.yingzhou.app.data

import android.content.SharedPreferences
import androidx.core.content.edit

/**
 * 偏好/落盘状态的类型安全读取：旧版本把同 key 存成别的类型时，Android
 * 类型化 getter 直接抛 ClassCastException（与 0.16.34 缓存强转崩同类）。
 * 能转换就转换并回写修复，不能转换就删掉坏值返回默认，绝不崩。
 */
fun SharedPreferences.getStringSafe(key: String, defValue: String?): String? {
    return try {
        getString(key, defValue)
    } catch (_: ClassCastException) {
        val value = all[key]?.toString()
        edit { if (value == null) remove(key) else putString(key, value) }
        value ?: defValue
    }
}

fun SharedPreferences.getBooleanSafe(key: String, defValue: Boolean): Boolean {
    return try {
        getBoolean(key, defValue)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is String -> raw.toBooleanStrictOrNull()
            is Number -> raw.toInt() != 0
            else -> null
        }
        edit { if (value == null) remove(key) else putBoolean(key, value) }
        value ?: defValue
    }
}

fun SharedPreferences.getIntSafe(key: String, defValue: Int): Int {
    return try {
        getInt(key, defValue)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            is Boolean -> if (raw) 1 else 0
            else -> null
        }
        edit { if (value == null) remove(key) else putInt(key, value) }
        value ?: defValue
    }
}

fun SharedPreferences.getLongSafe(key: String, defValue: Long): Long {
    return try {
        getLong(key, defValue)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull()
            is Boolean -> if (raw) 1L else 0L
            else -> null
        }
        edit { if (value == null) remove(key) else putLong(key, value) }
        value ?: defValue
    }
}

fun SharedPreferences.getFloatSafe(key: String, defValue: Float): Float {
    return try {
        getFloat(key, defValue)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Number -> raw.toFloat()
            is String -> raw.toFloatOrNull()
            else -> null
        }
        edit { if (value == null) remove(key) else putFloat(key, value) }
        value ?: defValue
    }
}

fun SharedPreferences.getStringSetSafe(
    key: String,
    defValue: MutableSet<String>?
): MutableSet<String>? {
    return try {
        getStringSet(key, defValue)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Set<*> -> raw.mapNotNull { it?.toString() }.toMutableSet()
            is String -> mutableSetOf(raw)
            else -> null
        }
        edit { if (value == null) remove(key) else putStringSet(key, value) }
        value ?: defValue
    }
}
