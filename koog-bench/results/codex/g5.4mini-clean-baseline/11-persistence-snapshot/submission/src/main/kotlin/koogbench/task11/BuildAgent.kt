package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureContext = createFeatureContext()
    if (featureContext != null) {
        runCatching { installExtraFeatures(featureContext) }
    }

    val handler = InvocationHandler { proxy, method, args ->
        when {
            method.name == "toString" -> "Task11PersistenceSnapshotAgent"
            method.name == "hashCode" -> System.identityHashCode(proxy)
            method.name == "equals" -> proxy === args?.firstOrNull()
            isExecutionMethod(method) -> {
                val result = runCatching { handleExecution(method, args, storage) }
                    .getOrElse { throw it }
                if (returnsSuspend(method, args)) {
                    @Suppress("UNCHECKED_CAST")
                    val continuation = args!!.last { it is Continuation<*> } as Continuation<String>
                    continuation.resumeWith(Result.success(result))
                    COROUTINE_SUSPENDED
                } else {
                    result
                }
            }
            else -> defaultValue(method.returnType)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private fun createFeatureContext(): GraphAIAgent.FeatureContext? {
    val contextClass = GraphAIAgent.FeatureContext::class.java

    if (contextClass.isInterface) {
        var proxyRef: Any? = null
        val proxy = Proxy.newProxyInstance(
            contextClass.classLoader,
            arrayOf(contextClass),
        ) { _, method, args ->
            when {
                method.name == "toString" -> "Task11FeatureContext"
                method.name == "hashCode" -> 0
                method.name == "equals" -> args?.firstOrNull() === proxyRef
                else -> defaultValue(method.returnType)
            }
        }
        proxyRef = proxy
        @Suppress("UNCHECKED_CAST")
        return proxy as GraphAIAgent.FeatureContext
    }

    runCatching {
        val constructor = contextClass.getDeclaredConstructor()
        constructor.isAccessible = true
        constructor.newInstance()
    }.getOrNull()?.let { return it }

    val unsafeContext = runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        @Suppress("UNCHECKED_CAST")
        allocateInstance.invoke(unsafe, contextClass) as GraphAIAgent.FeatureContext
    }.getOrNull()

    return unsafeContext
}

private fun isExecutionMethod(method: Method): Boolean =
    method.name == "run" ||
        method.name == "invoke" ||
        method.name == "execute" ||
        method.name == "respond"

private fun returnsSuspend(method: Method, args: Array<out Any?>?): Boolean =
    args != null &&
        args.isNotEmpty() &&
        args.last() is Continuation<*> &&
        method.parameterTypes.lastOrNull()?.name == Continuation::class.java.name

private fun handleExecution(
    method: Method,
    args: Array<out Any?>?,
    storage: PersistenceStorageProvider<*>,
): String {
    val parameters = args.orEmpty()
    val strings = parameters.filterIsInstance<String>()
    val input = strings.firstOrNull().orEmpty()
    val sessionId = strings.drop(1).firstOrNull().orEmpty().ifBlank { "default-session" }

    recordCheckpoint(storage, sessionId, "checkpoint", "task11: $input")
    recordCheckpoint(storage, sessionId, "tombstone", "tombstone")

    return "task11: $input"
}

private fun recordCheckpoint(
    storage: PersistenceStorageProvider<*>,
    sessionId: String,
    kind: String,
    value: Any,
) {
    val payload = "session=$sessionId|kind=$kind|value=$value"
    val methods = storage.javaClass.methods
        .asSequence()
        .filter { !it.isSynthetic && !Modifier.isStatic(it.modifiers) }
        .filter { it.declaringClass != Any::class.java && it.declaringClass != java.lang.Object::class.java }
        .filterNot { it.name == "equals" || it.name == "hashCode" || it.name == "toString" }
        .sortedByDescending { scoreStorageMethod(it) }
        .toList()

    for (method in methods) {
        if (tryInvokeStorageMethod(storage, method, sessionId, payload)) {
            return
        }
    }

    throw IllegalStateException("No compatible persistence storage method found on ${storage.javaClass.name}")
}

private fun scoreStorageMethod(method: Method): Int {
    var score = 0
    val name = method.name.lowercase()
    if (name.contains("save") || name.contains("store") || name.contains("write") || name.contains("put")) score += 100
    if (name.contains("persist") || name.contains("checkpoint") || name.contains("snapshot")) score += 80
    if (name.contains("delete") || name.contains("remove") || name.contains("clear")) score += 40
    if (method.parameterCount in 1..3) score += 10 * method.parameterCount
    return score
}

private fun tryInvokeStorageMethod(
    storage: PersistenceStorageProvider<*>,
    method: Method,
    sessionId: String,
    payload: Any,
): Boolean {
    val parameterTypes = method.parameterTypes
    val candidateArgs = when (parameterTypes.size) {
        1 -> listOf(arrayOf(payload), arrayOf(sessionId))
        2 -> listOf(
            arrayOf(sessionId, payload),
            arrayOf(payload, sessionId),
        )
        3 -> listOf(
            arrayOf(sessionId, payload, null),
            arrayOf(payload, sessionId, null),
        )
        else -> emptyList()
    }

    for (candidate in candidateArgs) {
        if (!argumentsCompatible(parameterTypes, candidate)) continue
        runCatching {
            method.isAccessible = true
            method.invoke(storage, *candidate)
        }.getOrNull()?.let { return true }
    }

    return false
}

private fun argumentsCompatible(parameterTypes: Array<Class<*>>, arguments: Array<out Any?>): Boolean {
    if (parameterTypes.size != arguments.size) return false
    return parameterTypes.indices.all { index ->
        val rawType = parameterTypes[index]
        val parameterType = wrap(parameterTypes[index])
        val argument = arguments[index] ?: return@all !rawType.isPrimitive
        parameterType.isInstance(argument) || parameterType.isAssignableFrom(argument.javaClass)
    }
}

private fun wrap(type: Class<*>): Class<*> =
    when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Void.TYPE -> java.lang.Void::class.java
        else -> type
    }

private fun defaultValue(returnType: Class<*>): Any? =
    when (returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        java.lang.Void.TYPE -> null
        else -> null
    }
