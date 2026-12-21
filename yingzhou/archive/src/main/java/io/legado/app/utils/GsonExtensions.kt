package io.legado.app.utils

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonDeserializationContext
import com.google.gson.JsonDeserializer
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.JsonSyntaxException
import com.google.gson.Strictness
import com.google.gson.ToNumberPolicy
import com.google.gson.internal.LinkedTreeMap
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonWriter
import io.legado.app.data.entities.rule.BookInfoRule
import io.legado.app.data.entities.rule.ContentRule
import io.legado.app.data.entities.rule.ExploreRule
import io.legado.app.data.entities.rule.ReviewRule
import io.legado.app.data.entities.rule.SearchRule
import io.legado.app.data.entities.rule.TocRule
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Field
import java.lang.reflect.GenericArrayType
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type
import java.lang.reflect.TypeVariable
import java.lang.reflect.WildcardType
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.ceil

val INITIAL_GSON: Gson by lazy {
    GsonBuilder()
        .registerTypeAdapter(
            object : TypeToken<Map<String?, Any?>?>() {}.type,
            MapDeserializerDoubleAsIntFix()
        )
        .registerTypeAdapter(Int::class.java, IntJsonDeserializer())
        .registerTypeAdapter(String::class.java, StringJsonDeserializer())
        .setObjectToNumberStrategy(ToNumberPolicy.LONG_OR_DOUBLE)
        .disableHtmlEscaping()
        .setPrettyPrinting()
        .create()
}

val GSON: Gson by lazy {
    INITIAL_GSON.newBuilder()
        .registerTypeAdapter(ExploreRule::class.java, ExploreRule.jsonDeserializer)
        .registerTypeAdapter(SearchRule::class.java, SearchRule.jsonDeserializer)
        .registerTypeAdapter(BookInfoRule::class.java, BookInfoRule.jsonDeserializer)
        .registerTypeAdapter(TocRule::class.java, TocRule.jsonDeserializer)
        .registerTypeAdapter(ContentRule::class.java, ContentRule.jsonDeserializer)
        .registerTypeAdapter(ReviewRule::class.java, ReviewRule.jsonDeserializer)
        .create()
}

val GSONStrict: Gson by lazy {
    GSON.newBuilder()
        .setStrictness(Strictness.STRICT)
        .create()
}

inline fun <reified T> genericType(): Type = object : TypeToken<T>() {}.type

/**
 * Gson 反射填充不做字段类型检查：旧版缓存里字段类型变了（如 List 变 String、
 * Int 变 Double），fromJson 本身不报错，强转崩溃延迟到 UI 访问该字段时才爆
 * （0.16.34 真机 ExploreFragment.readModernDiscoverCache ClassCastException）。
 * 解析后立即按声明类型深校验对象图，类型不符在解析期抛 JsonSyntaxException，
 * 让既有 runCatching/Result 调用方走清缓存/降级路径，而不是带毒对象进 UI。
 * 只查类型不查 null（Gson 绕过构造器默认值，缺字段为 null 是既有语义）。
 */
@PublishedApi
internal object GsonTypeValidator {

    private const val MAX_DEPTH = 96
    private const val MAX_NODES = 500_000
    private val fieldCache = ConcurrentHashMap<Class<*>, List<Field>>()
    private val exactTypes: Set<Class<*>> = setOf(
        String::class.java, Boolean::class.javaObjectType, Byte::class.javaObjectType,
        Short::class.javaObjectType, Int::class.javaObjectType, Long::class.javaObjectType,
        Float::class.javaObjectType, Double::class.javaObjectType, Char::class.javaObjectType
    )

    fun validate(value: Any?, type: Type) {
        val state = State()
        check(value, type, 0, state)
    }

    private class State {
        var nodes = 0
        val visited: MutableSet<Any> =
            Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    }

    private fun mismatch(type: Type, value: Any): Nothing =
        throw JsonSyntaxException(
            "缓存/配置字段类型不兼容: 期望 $type, 实际 ${value.javaClass.name}"
        )

    private fun check(value: Any?, type: Type, depth: Int, state: State) {
        if (value == null || depth > MAX_DEPTH) return
        if (++state.nodes > MAX_NODES) return
        when (type) {
            is ParameterizedType -> {
                val raw = type.rawType as? Class<*> ?: return
                checkRaw(value, raw, type.actualTypeArguments, depth, state)
            }
            is WildcardType -> {
                val upper = type.upperBounds.firstOrNull()
                if (upper != null && upper != Any::class.java) {
                    check(value, upper, depth, state)
                } else {
                    walkValue(value, depth, state)
                }
            }
            is GenericArrayType -> {
                if (!value.javaClass.isArray) mismatch(type, value)
                checkArray(value, type.genericComponentType, depth, state)
            }
            is TypeVariable<*> -> walkValue(value, depth, state)
            is Class<*> -> checkRaw(value, type, emptyArray(), depth, state)
            else -> walkValue(value, depth, state)
        }
    }

    private fun checkRaw(
        value: Any,
        raw: Class<*>,
        typeArgs: Array<Type>,
        depth: Int,
        state: State
    ) {
        val normalized = if (raw.isPrimitive) wrapperOf(raw) else raw
        if (normalized == Any::class.java) {
            walkValue(value, depth, state)
            return
        }
        if (!normalized.isInstance(value)) mismatch(raw, value)
        if (normalized in exactTypes && value.javaClass != normalized) {
            mismatch(raw, value)
        }
        when {
            normalized.isArray -> checkArray(
                value, normalized.componentType ?: Any::class.java, depth, state
            )
            Collection::class.java.isAssignableFrom(normalized) -> {
                if (!state.visited.add(value)) return
                val elementType = typeArgs.getOrNull(0) ?: Any::class.java
                for (element in value as Collection<*>) {
                    check(element, elementType, depth + 1, state)
                }
            }
            Map::class.java.isAssignableFrom(normalized) -> {
                if (!state.visited.add(value)) return
                val keyType = typeArgs.getOrNull(0) ?: Any::class.java
                val valueType = typeArgs.getOrNull(1) ?: Any::class.java
                for ((k, v) in value as Map<*, *>) {
                    check(k, keyType, depth + 1, state)
                    check(v, valueType, depth + 1, state)
                }
            }
            else -> walkFields(value, depth, state)
        }
    }

    private fun checkArray(value: Any, componentType: Type, depth: Int, state: State) {
        if (!state.visited.add(value)) return
        val length = ReflectArray.getLength(value)
        for (i in 0 until length) {
            check(ReflectArray.get(value, i), componentType, depth + 1, state)
        }
    }

    /** 声明类型为 Any/类型变量时仍深查实际对象内部字段。 */
    private fun walkValue(value: Any, depth: Int, state: State) {
        when (value) {
            is Collection<*> -> {
                if (!state.visited.add(value)) return
                for (element in value) check(element, Any::class.java, depth + 1, state)
            }
            is Map<*, *> -> {
                if (!state.visited.add(value)) return
                for ((k, v) in value) {
                    check(k, Any::class.java, depth + 1, state)
                    check(v, Any::class.java, depth + 1, state)
                }
            }
            else -> if (value.javaClass.isArray) {
                checkArray(value, Any::class.java, depth, state)
            } else {
                walkFields(value, depth, state)
            }
        }
    }

    private fun walkFields(value: Any, depth: Int, state: State) {
        val clazz = value.javaClass
        if (isLeafClass(clazz)) return
        if (!state.visited.add(value)) return
        for (field in fieldsOf(clazz)) {
            val fieldValue = try {
                field.get(value)
            } catch (_: Exception) {
                continue
            }
            check(fieldValue, field.genericType, depth + 1, state)
        }
    }

    private fun isLeafClass(clazz: Class<*>): Boolean {
        if (clazz.isEnum || clazz.isPrimitive) return true
        val name = clazz.name
        return name.startsWith("java.") || name.startsWith("javax.") ||
            name.startsWith("android.") || name.startsWith("androidx.") ||
            name.startsWith("kotlin.") || name.startsWith("kotlinx.") ||
            name.startsWith("com.google.gson.") || name.startsWith("org.json.") ||
            name.startsWith("com.google.android.")
    }

    private fun fieldsOf(clazz: Class<*>): List<Field> =
        fieldCache.getOrPut(clazz) {
            val fields = mutableListOf<Field>()
            var current: Class<*>? = clazz
            while (current != null && !isLeafClass(current)) {
                for (field in current.declaredFields) {
                    if (Modifier.isStatic(field.modifiers) ||
                        Modifier.isTransient(field.modifiers) || field.isSynthetic
                    ) {
                        continue
                    }
                    try {
                        field.isAccessible = true
                    } catch (_: Exception) {
                        continue
                    }
                    fields.add(field)
                }
                current = current.superclass
            }
            fields
        }

    private fun wrapperOf(primitive: Class<*>): Class<*> = when (primitive) {
        Boolean::class.javaPrimitiveType -> Boolean::class.javaObjectType
        Byte::class.javaPrimitiveType -> Byte::class.javaObjectType
        Short::class.javaPrimitiveType -> Short::class.javaObjectType
        Int::class.javaPrimitiveType -> Int::class.javaObjectType
        Long::class.javaPrimitiveType -> Long::class.javaObjectType
        Float::class.javaPrimitiveType -> Float::class.javaObjectType
        Double::class.javaPrimitiveType -> Double::class.javaObjectType
        Char::class.javaPrimitiveType -> Char::class.javaObjectType
        else -> primitive
    }
}

inline fun <reified T> Gson.fromJsonObject(json: String?): Result<T> {
    return runCatching<T> {
        if (json == null) {
            throw JsonSyntaxException("解析字符串为空")
        }
        val type = genericType<T>()
        val parsed = fromJson<Any>(json, type)
            ?: throw JsonSyntaxException("解析结果为空")
        GsonTypeValidator.validate(parsed, type)
        @Suppress("UNCHECKED_CAST")
        parsed as T
    }
}

inline fun <reified T> Gson.fromJsonArray(json: String?): Result<List<T>> {
    return runCatching<List<T>> {
        if (json == null) {
            throw JsonSyntaxException("解析字符串为空")
        }
        val type = TypeToken.getParameterized(List::class.java, genericType<T>()).type
        val list = fromJson<Any>(json, type) as? List<T?>
            ?: throw JsonSyntaxException("解析结果为空")
        if (list.contains(null)) {
            throw JsonSyntaxException(
                "列表不能存在null元素，可能是json格式错误，通常为列表存在多余的逗号所致"
            )
        }
        GsonTypeValidator.validate(list, type)
        @Suppress("UNCHECKED_CAST")
        list as List<T>
    }
}

inline fun <reified T> Gson.fromJsonObject(inputStream: InputStream?): Result<T> {
    return runCatching<T> {
        if (inputStream == null) {
            throw JsonSyntaxException("解析流为空")
        }
        val type = genericType<T>()
        val reader = InputStreamReader(inputStream)
        val parsed = fromJson<Any>(reader, type)
            ?: throw JsonSyntaxException("解析结果为空")
        GsonTypeValidator.validate(parsed, type)
        @Suppress("UNCHECKED_CAST")
        parsed as T
    }
}

inline fun <reified T> Gson.fromJsonArray(inputStream: InputStream?): Result<List<T>> {
    return runCatching<List<T>> {
        if (inputStream == null) {
            throw JsonSyntaxException("解析流为空")
        }
        val type = TypeToken.getParameterized(List::class.java, genericType<T>()).type
        val reader = InputStreamReader(inputStream)
        val list = fromJson<Any>(reader, type) as? List<T?>
            ?: throw JsonSyntaxException("解析结果为空")
        if (list.contains(null)) {
            throw JsonSyntaxException(
                "列表不能存在null元素，可能是json格式错误，通常为列表存在多余的逗号所致"
            )
        }
        GsonTypeValidator.validate(list, type)
        @Suppress("UNCHECKED_CAST")
        list as List<T>
    }
}

/**
 * 直调 Gson.fromJson 的安全替代：任何解析/字段类型不兼容都返回 null 不崩，
 * 供缓存/落盘配置读取处使用（调用方拿到 null 后清缓存重建）。
 */
fun <T> Gson.fromJsonSafe(json: String?, clazz: Class<T>): T? =
    runCatching<T?> {
        if (json.isNullOrBlank()) {
            null
        } else {
            fromJson(json, clazz)?.also { GsonTypeValidator.validate(it, clazz) }
        }
    }.getOrNull()

fun <T> Gson.fromJsonSafe(element: JsonElement?, clazz: Class<T>): T? =
    runCatching<T?> {
        if (element == null || element.isJsonNull) {
            null
        } else {
            fromJson(element, clazz)?.also { GsonTypeValidator.validate(it, clazz) }
        }
    }.getOrNull()

fun Gson.fromJsonSafe(json: String?, type: Type): Any? =
    runCatching<Any?> {
        if (json.isNullOrBlank()) {
            null
        } else {
            fromJson<Any>(json, type)?.also { GsonTypeValidator.validate(it, type) }
        }
    }.getOrNull()

fun Gson.writeToOutputStream(out: OutputStream, any: Any) {
    val writer = JsonWriter(OutputStreamWriter(out, "UTF-8"))
    writer.setIndent("  ")
    if (any is List<*>) {
        writer.beginArray()
        any.forEach {
            it?.let {
                toJson(it, it::class.java, writer)
            }
        }
        writer.endArray()
    } else {
        toJson(any, any::class.java, writer)
    }
    writer.close()
}

/**
 *
 */
class StringJsonDeserializer : JsonDeserializer<String?> {

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type,
        context: JsonDeserializationContext?
    ): String? {
        return when {
            json.isJsonPrimitive -> json.asString
            json.isJsonNull -> null
            else -> json.toString()
        }
    }

}

/**
 * int类型转化失败时跳过
 */
class IntJsonDeserializer : JsonDeserializer<Int?> {

    override fun deserialize(
        json: JsonElement,
        typeOfT: Type?,
        context: JsonDeserializationContext?
    ): Int? {
        return when {
            json.isJsonPrimitive -> {
                val prim = json.asJsonPrimitive
                if (prim.isNumber) {
                    prim.asNumber.toInt()
                } else {
                    null
                }
            }

            else -> null
        }
    }

}

/**
 * 修复Int变为Double的问题
 */
class MapDeserializerDoubleAsIntFix :
    JsonDeserializer<Map<String, Any?>?> {

    @Throws(JsonParseException::class)
    override fun deserialize(
        jsonElement: JsonElement,
        type: Type,
        jsonDeserializationContext: JsonDeserializationContext
    ): Map<String, Any?>? {
        @Suppress("unchecked_cast")
        return read(jsonElement) as? Map<String, Any?>
    }

    fun read(json: JsonElement): Any? {
        when {
            json.isJsonArray -> {
                val list: MutableList<Any?> = ArrayList()
                val arr = json.asJsonArray
                for (anArr in arr) {
                    list.add(read(anArr))
                }
                return list
            }

            json.isJsonObject -> {
                val map: MutableMap<String, Any?> =
                    LinkedTreeMap()
                val obj = json.asJsonObject
                val entitySet =
                    obj.entrySet()
                for ((key, value) in entitySet) {
                    map[key] = read(value)
                }
                return map
            }

            json.isJsonPrimitive -> {
                val prim = json.asJsonPrimitive
                when {
                    prim.isBoolean -> {
                        return prim.asBoolean
                    }

                    prim.isString -> {
                        return prim.asString
                    }

                    prim.isNumber -> {
                        val num: Number = prim.asNumber
                        // here you can handle double int/long values
                        // and return any type you want
                        // this solution will transform 3.0 float to long values
                        return if (ceil(num.toDouble()) == num.toLong().toDouble()) {
                            num.toLong()
                        } else {
                            num.toDouble()
                        }
                    }
                }
            }
        }
        return null
    }

}