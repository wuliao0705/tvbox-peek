package dev.yingzhou.app.push

import java.lang.reflect.InvocationTargetException

/**
 * Real published libtorrent4j JNI entry points; loader failure is never
 * treated as success. 签名以 libtorrent4j 2.1.0-39 javadoc 为准：
 * 反射找不到方法时抛带方法名与实参类型的异常，不再裸抛
 * NoSuchElementException 让上层误判成网络/做种问题。
 */
internal object TorrentNative {
    fun type(name: String): Class<*> = Class.forName("org.libtorrent4j.$name")

    fun create(name: String, vararg args: Any): Any =
        type(name).constructors.firstOrNull { matches(it.parameterTypes, args) }
            ?.newInstance(*args)
            ?: throw NoSuchMethodException(
                "libtorrent4j 无构造 $name(${args.joinToString { it.javaClass.simpleName }})")

    private fun matches(types: Array<Class<*>>, args: Array<out Any>): Boolean =
        types.size == args.size && types.indices.all {
            types[it].isInstance(args[it]) ||
                (types[it] == Integer.TYPE && args[it] is Int) ||
                (types[it] == java.lang.Long.TYPE && args[it] is Long) ||
                (types[it] == java.lang.Boolean.TYPE && args[it] is Boolean) ||
                (types[it] == java.lang.Byte.TYPE && args[it] is Byte)
        }

    fun call(target: Any, method: String, vararg args: Any): Any? {
        val found = target.javaClass.methods.firstOrNull {
            it.name == method && matches(it.parameterTypes, args)
        } ?: throw NoSuchMethodException(
            "libtorrent4j 无方法 ${target.javaClass.simpleName}.$method" +
                "(${args.joinToString { it.javaClass.simpleName }})")
        return try {
            found.invoke(target, *args)
        } catch (e: InvocationTargetException) {
            throw (e.targetException as? Exception
                ?: IllegalStateException("磁力 JNI 无法加载", e.targetException))
        }
    }

    fun static(name: String, method: String, vararg args: Any): Any {
        val found = type(name).methods.firstOrNull {
            it.name == method && matches(it.parameterTypes, args)
        } ?: throw NoSuchMethodException(
            "libtorrent4j 无静态方法 $name.$method" +
                "(${args.joinToString { it.javaClass.simpleName }})")
        return try {
            found.invoke(null, *args)
        } catch (e: InvocationTargetException) {
            throw (e.targetException as? Exception
                ?: IllegalStateException("磁力 JNI 无法加载", e.targetException))
        } ?: throw IllegalStateException("libtorrent4j $name.$method 返回空")
    }

    fun constant(name: String, field: String): Any = type(name).getField(field).get(null)
}
