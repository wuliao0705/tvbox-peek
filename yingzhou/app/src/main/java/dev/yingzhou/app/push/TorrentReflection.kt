package dev.yingzhou.app.push

import java.lang.reflect.InvocationTargetException

/** Real published libtorrent4j JNI entry points; loader failure is never treated as success. */
internal object TorrentNative {
    fun type(name: String): Class<*> = Class.forName("org.libtorrent4j.$name")
    fun create(name: String, vararg args: Any): Any = type(name).constructors.first { matches(it.parameterTypes, args) }.newInstance(*args)
    private fun matches(types: Array<Class<*>>, args: Array<out Any>): Boolean = types.size == args.size && types.indices.all {
        types[it].isInstance(args[it]) || (types[it] == Integer.TYPE && args[it] is Int) ||
            (types[it] == java.lang.Boolean.TYPE && args[it] is Boolean)
    }
    fun call(target: Any, method: String, vararg args: Any): Any? = try {
        target.javaClass.methods.first { it.name == method && matches(it.parameterTypes, args) }.invoke(target, *args)
    } catch (e: InvocationTargetException) { throw (e.targetException as? Exception ?: IllegalStateException("磁力 JNI 无法加载", e.targetException)) }
    fun static(name: String, method: String, vararg args: Any): Any = type(name).methods.first { it.name == method && matches(it.parameterTypes, args) }.invoke(null, *args)
    fun constant(name: String, field: String): Any = type(name).getField(field).get(null)
}
