@file:Suppress("unused")

package io.legado.app.utils

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import splitties.init.appCtx
import java.io.File

/**
 * 获取自定义路径的SharedPreferences, 用反射生成 SharedPreferences
 * @param dir 目录路径
 * @param fileName 文件名,不需要 '.xml' 后缀
 * @return SharedPreferences
 */
@SuppressLint("DiscouragedPrivateApi")
fun Context.getSharedPreferences(
    dir: String,
    fileName: String
): SharedPreferences? {
    try {
        // 获取 ContextWrapper对象中的mBase变量。该变量保存了 ContextImpl 对象
        val fieldMBase = ContextWrapper::class.java.getDeclaredField("mBase")
        fieldMBase.isAccessible = true
        // 获取 mBase变量
        val objMBase = fieldMBase.get(this)
        // 获取 ContextImpl。mPreferencesDir变量，该变量保存了数据文件的保存路径
        val fieldMPreferencesDir = objMBase.javaClass.getDeclaredField("mPreferencesDir")
        fieldMPreferencesDir.isAccessible = true
        // 创建自定义路径
        val file = File(dir)
        // 修改mPreferencesDir变量的值
        fieldMPreferencesDir.set(objMBase, file)
        // 返回修改路径以后的 SharedPreferences :%FILE_PATH%/%fileName%.xml
        return getSharedPreferences(fileName, Activity.MODE_PRIVATE)
    } catch (e: NoSuchFieldException) {
        e.printOnDebug()
    } catch (e: IllegalArgumentException) {
        e.printOnDebug()
    } catch (e: IllegalAccessException) {
        e.printOnDebug()
    }
    return null
}

// 旧版本把同 key 存成别的类型时，Android 类型化 getter 直接抛
// ClassCastException。以下读取统一兜底：能转换就转换并回写修复，
// 不能转换就删掉坏值返回默认，绝不让偏好/缓存读崩溃。
fun SharedPreferences.getString(key: String): String? {
    return try {
        getString(key, null)
    } catch (_: ClassCastException) {
        val value = all[key]?.toString()
        edit { if (value == null) remove(key) else putString(key, value) }
        value
    }
}

fun SharedPreferences.putString(key: String, value: String) {
    edit {
        putString(key, value)
    }
}

fun SharedPreferences.getBoolean(key: String): Boolean {
    return try {
        getBoolean(key, false)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is String -> raw.toBooleanStrictOrNull()
            is Number -> raw.toInt() != 0
            else -> null
        }
        edit { if (value == null) remove(key) else putBoolean(key, value) }
        value ?: false
    }
}

fun SharedPreferences.putBoolean(key: String, value: Boolean) {
    edit {
        putBoolean(key, value)
    }
}

fun SharedPreferences.getInt(key: String): Int {
    return try {
        getInt(key, 0)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Number -> raw.toInt()
            is String -> raw.toIntOrNull()
            is Boolean -> if (raw) 1 else 0
            else -> null
        }
        edit { if (value == null) remove(key) else putInt(key, value) }
        value ?: 0
    }
}

fun SharedPreferences.putInt(key: String, value: Int) {
    edit {
        putInt(key, value)
    }
}

fun SharedPreferences.getLong(key: String): Long {
    return try {
        getLong(key, 0)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Number -> raw.toLong()
            is String -> raw.toLongOrNull()
            is Boolean -> if (raw) 1L else 0L
            else -> null
        }
        edit { if (value == null) remove(key) else putLong(key, value) }
        value ?: 0L
    }
}

fun SharedPreferences.putLong(key: String, value: Long) {
    edit {
        putLong(key, value)
    }
}

fun SharedPreferences.getFloat(key: String): Float {
    return try {
        getFloat(key, 0f)
    } catch (_: ClassCastException) {
        val value = when (val raw = all[key]) {
            is Number -> raw.toFloat()
            is String -> raw.toFloatOrNull()
            else -> null
        }
        edit { if (value == null) remove(key) else putFloat(key, value) }
        value ?: 0f
    }
}

fun SharedPreferences.putFloat(key: String, value: Float) {
    edit {
        putFloat(key, value)
    }
}

// 带默认值的版本：供全仓直接 prefs.getX(key, def) 调用迁移，语义同上。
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

fun SharedPreferences.remove(key: String) {
    edit {
        remove(key)
    }
}

fun LifecycleOwner.observeSharedPreferences(
    prefs: SharedPreferences = appCtx.defaultSharedPreferences,
    l: SharedPreferences.OnSharedPreferenceChangeListener
) {
    val observer = object : DefaultLifecycleObserver {
        override fun onCreate(owner: LifecycleOwner) {
            prefs.registerOnSharedPreferenceChangeListener(l)
        }

        override fun onDestroy(owner: LifecycleOwner) {
            prefs.unregisterOnSharedPreferenceChangeListener(l)
            lifecycle.removeObserver(this)
        }

        override fun onPause(owner: LifecycleOwner) {
            prefs.unregisterOnSharedPreferenceChangeListener(l)
        }

        override fun onResume(owner: LifecycleOwner) {
            prefs.registerOnSharedPreferenceChangeListener(l)
        }
    }
    lifecycle.addObserver(observer)
}
