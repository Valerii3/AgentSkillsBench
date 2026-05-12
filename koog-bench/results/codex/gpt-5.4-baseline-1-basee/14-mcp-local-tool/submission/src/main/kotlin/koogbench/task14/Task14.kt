package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

@Suppress("UNCHECKED_CAST")
suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val featureInstaller: (Any?) -> Unit = { context ->
        requireNotNull(context) { "GraphAIAgent feature context was null." }
        val installed = installMcpOnContext(context, stdioMcpProcess)
        require(installed) { "Unable to install MCP tools on GraphAIAgent feature context." }
        (installExtraFeatures as (Any?) -> Unit).invoke(context)
    }

    return buildGraphAgent(executor, stdioMcpProcess, featureInstaller)
        ?: error("Unable to construct a Koog GraphAIAgent compatible with the provided MCP process.")
}

private fun buildGraphAgent(
    executor: PromptExecutor,
    process: Process,
    featureInstaller: (Any?) -> Unit,
): AIAgent<String, String>? {
    val graphClass = GraphAIAgent::class.java
    val aiAgentClass = AIAgent::class.java

    val companionTargets = listOfNotNull(
        companionInstance(graphClass)?.let { it::class.java to it },
        companionInstance(aiAgentClass)?.let { it::class.java to it },
    )

    val methodTargets = buildList {
        add(graphClass to null)
        add(aiAgentClass to null)
        addAll(companionTargets)
    }

    val factoryMethods = methodTargets
        .flatMap { (type, receiver) ->
            type.declaredMethods
                .filter { method ->
                    aiAgentClass.isAssignableFrom(method.returnType) &&
                        method.parameterTypes.none { it.name == "kotlin.coroutines.Continuation" }
                }
                .map { method -> receiver to method }
        }
        .sortedBy { (_, method) -> factoryScore(method.name, method.parameterTypes) }

    for ((receiver, method) in factoryMethods) {
        runCatching {
            method.isAccessible = true
            val args = buildDirectArgs(method.parameterTypes, executor, process, featureInstaller) ?: return@runCatching null
            method.invoke(receiver, *args)
        }.getOrNull()?.let { return it as AIAgent<String, String> }
    }

    val constructors = graphClass.declaredConstructors
        .sortedBy { constructor -> factoryScore("<init>", constructor.parameterTypes) }

    for (constructor in constructors) {
        runCatching {
            constructor.isAccessible = true
            val args = buildDirectArgs(constructor.parameterTypes, executor, process, featureInstaller)
            if (args != null) {
                return@runCatching constructor.newInstance(*args)
            }

            val defaultPlan = buildDefaultConstructorArgs(constructor, executor, process, featureInstaller)
                ?: return@runCatching null
            constructor.newInstance(*defaultPlan)
        }.getOrNull()?.let { return it as AIAgent<String, String> }
    }

    return null
}

private fun buildDirectArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    process: Process,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            type.isAssignableFrom(executor::class.java) || type == PromptExecutor::class.java -> args[index] = executor
            type.isAssignableFrom(process::class.java) || type == Process::class.java -> args[index] = process
            isFunction1(type) -> args[index] = featureInstaller
            type == Boolean::class.javaPrimitiveType -> args[index] = false
            type == Int::class.javaPrimitiveType -> args[index] = 0
            type == Long::class.javaPrimitiveType -> args[index] = 0L
            type == Double::class.javaPrimitiveType -> args[index] = 0.0
            type == Float::class.javaPrimitiveType -> args[index] = 0f
            type == Short::class.javaPrimitiveType -> args[index] = 0.toShort()
            type == Byte::class.javaPrimitiveType -> args[index] = 0.toByte()
            type == Char::class.javaPrimitiveType -> args[index] = 0.toChar()
            type == String::class.java -> args[index] = "You are a helpful assistant."
            type.isEnum -> args[index] = type.enumConstants?.firstOrNull()
            else -> args[index] = singletonFor(type) ?: return null
        }
    }

    return args
}

private fun buildDefaultConstructorArgs(
    constructor: Constructor<*>,
    executor: PromptExecutor,
    process: Process,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val types = constructor.parameterTypes
    if (types.isEmpty() || types.last().name != "kotlin.jvm.internal.DefaultConstructorMarker") {
        return null
    }

    var maskCount = 0
    var cursor = types.lastIndex - 1
    while (cursor >= 0 && types[cursor] == Int::class.javaPrimitiveType) {
        maskCount++
        cursor--
    }
    if (maskCount == 0) {
        return null
    }

    val originalCount = types.size - maskCount - 1
    val args = arrayOfNulls<Any?>(types.size)
    val masks = IntArray(maskCount)

    for (index in 0 until originalCount) {
        val type = types[index]
        val value = when {
            type.isAssignableFrom(executor::class.java) || type == PromptExecutor::class.java -> executor
            type.isAssignableFrom(process::class.java) || type == Process::class.java -> process
            isFunction1(type) -> featureInstaller
            type == Boolean::class.javaPrimitiveType -> false
            type == Int::class.javaPrimitiveType -> 0
            type == Long::class.javaPrimitiveType -> 0L
            type == Double::class.javaPrimitiveType -> 0.0
            type == Float::class.javaPrimitiveType -> 0f
            type == Short::class.javaPrimitiveType -> 0.toShort()
            type == Byte::class.javaPrimitiveType -> 0.toByte()
            type == Char::class.javaPrimitiveType -> 0.toChar()
            else -> null
        }

        val useDefault = value == null
        args[index] = value
        if (useDefault) {
            masks[index / 32] = masks[index / 32] or (1 shl (index % 32))
        }
    }

    for (maskIndex in masks.indices) {
        args[originalCount + maskIndex] = masks[maskIndex]
    }
    args[types.lastIndex] = null

    return args
}

private fun installMcpOnContext(context: Any, process: Process): Boolean {
    val mcpMethods = context::class.java.methods
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("mcp") || (name.contains("tool") && name.contains("registry"))
        }
        .sortedBy { method -> installScore(method) }

    for (method in mcpMethods) {
        if (tryInvokeInstaller(context, method, process)) {
            return true
        }
    }

    val installMethods = context::class.java.methods
        .filter { method -> method.name == "install" }
        .sortedBy { method -> installScore(method) }

    for (method in installMethods) {
        if (tryInvokeInstallMethod(context, method, process)) {
            return true
        }
    }

    return configureProcessAwareObject(context, process, depth = 2)
}

private fun tryInvokeInstaller(target: Any, method: Method, process: Process): Boolean {
    return buildInstallerArgs(method.parameterTypes, process)?.let { args ->
        runCatching {
            method.isAccessible = true
            method.invoke(target, *args)
        }.isSuccess
    } ?: false
}

private fun tryInvokeInstallMethod(target: Any, method: Method, process: Process): Boolean {
    val types = method.parameterTypes
    if (types.isEmpty()) {
        return false
    }

    val featureArg = singletonFor(types[0]) ?: return false
    val args = arrayOfNulls<Any?>(types.size)
    args[0] = featureArg

    for (index in 1 until types.size) {
        val type = types[index]
        args[index] = when {
            isFunction1(type) -> ({ nested: Any? ->
                if (nested != null) {
                    configureProcessAwareObject(nested, process, depth = 2)
                }
            })
            type.isAssignableFrom(process::class.java) || type == Process::class.java -> process
            else -> return false
        }
    }

    return runCatching {
        method.isAccessible = true
        method.invoke(target, *args)
    }.isSuccess
}

private fun buildInstallerArgs(parameterTypes: Array<Class<*>>, process: Process): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)

    for ((index, type) in parameterTypes.withIndex()) {
        args[index] = when {
            type.isAssignableFrom(process::class.java) || type == Process::class.java -> process
            type == InputStream::class.java -> process.inputStream
            type == OutputStream::class.java -> process.outputStream
            isFunction1(type) -> ({ nested: Any? ->
                if (nested != null) {
                    configureProcessAwareObject(nested, process, depth = 2)
                }
            })
            else -> singletonFor(type) ?: return null
        }
    }

    return args
}

private fun configureProcessAwareObject(target: Any, process: Process, depth: Int): Boolean {
    if (depth < 0) {
        return false
    }

    var configured = false

    for (field in target::class.java.declaredFields) {
        configured = setProcessField(target, field, process) || configured
    }

    val methods = target::class.java.methods
        .sortedBy { method -> installScore(method) }

    for (method in methods) {
        if (method.parameterCount == 0 && shouldRecurseInto(method)) {
            val nested = runCatching {
                method.isAccessible = true
                method.invoke(target)
            }.getOrNull() ?: continue
            configured = configureProcessAwareObject(nested, process, depth - 1) || configured
            continue
        }

        val args = when {
            method.parameterCount == 1 -> singleProcessArgument(method.parameterTypes[0], process)
            method.parameterCount == 2 -> pairProcessArguments(method.parameterTypes, process)
            else -> null
        } ?: continue

        configured = runCatching {
            method.isAccessible = true
            method.invoke(target, *args)
        }.isSuccess || configured
    }

    return configured
}

private fun setProcessField(target: Any, field: Field, process: Process): Boolean {
    val value = when {
        field.type.isAssignableFrom(process::class.java) || field.type == Process::class.java -> process
        field.type == InputStream::class.java -> process.inputStream
        field.type == OutputStream::class.java -> process.outputStream
        else -> return false
    }

    return runCatching {
        field.isAccessible = true
        field.set(target, value)
    }.isSuccess
}

private fun singleProcessArgument(type: Class<*>, process: Process): Array<Any?>? = when {
    type.isAssignableFrom(process::class.java) || type == Process::class.java -> arrayOf(process)
    type == InputStream::class.java -> arrayOf(process.inputStream)
    type == OutputStream::class.java -> arrayOf(process.outputStream)
    else -> null
}

private fun pairProcessArguments(types: Array<Class<*>>, process: Process): Array<Any?>? {
    val first = types[0]
    val second = types[1]

    return when {
        first == InputStream::class.java && second == OutputStream::class.java ->
            arrayOf(process.inputStream, process.outputStream)

        first == OutputStream::class.java && second == InputStream::class.java ->
            arrayOf(process.outputStream, process.inputStream)

        else -> null
    }
}

private fun singletonFor(type: Class<*>): Any? {
    if (type.isEnum) {
        return type.enumConstants?.firstOrNull()
    }

    runCatching {
        val field = type.getDeclaredField("INSTANCE")
        field.isAccessible = true
        return field.get(null)
    }

    type.declaredFields
        .firstOrNull { field ->
            Modifier.isStatic(field.modifiers) && type.isAssignableFrom(field.type)
        }
        ?.let { field ->
            runCatching {
                field.isAccessible = true
                return field.get(null)
            }
        }

    return type.declaredConstructors
        .firstOrNull { it.parameterCount == 0 }
        ?.let { constructor ->
            runCatching {
                constructor.isAccessible = true
                constructor.newInstance()
            }.getOrNull()
        }
}

private fun companionInstance(type: Class<*>): Any? = runCatching {
    val field = type.getDeclaredField("Companion")
    field.isAccessible = true
    field.get(null)
}.getOrNull()

private fun shouldRecurseInto(method: Method): Boolean {
    val name = method.name.lowercase()
    return method.returnType != Void.TYPE &&
        !method.returnType.isPrimitive &&
        (name.contains("mcp") || name.contains("tool") || name.contains("transport") || name.contains("config"))
}

private fun isFunction1(type: Class<*>): Boolean =
    type.name == "kotlin.jvm.functions.Function1" || type.interfaces.any { it.name == "kotlin.jvm.functions.Function1" }

private fun installScore(method: Method): String {
    val name = method.name.lowercase()
    val weight = when {
        name.contains("mcp") -> "0"
        name.contains("tool") && name.contains("registry") -> "1"
        name == "install" -> "2"
        else -> "9"
    }
    return "$weight:${method.parameterCount}:$name"
}

private fun factoryScore(name: String, parameterTypes: Array<Class<*>>): String {
    val normalized = name.lowercase()
    val weight = when {
        normalized.contains("agent") -> "0"
        normalized.contains("build") -> "1"
        normalized.contains("create") -> "2"
        normalized == "invoke" -> "3"
        normalized == "<init>" -> "4"
        else -> "9"
    }
    val interesting = parameterTypes.count { type ->
        type == PromptExecutor::class.java ||
            type == Process::class.java ||
            isFunction1(type)
    }
    return "$weight:${parameterTypes.size - interesting}:$normalized"
}
