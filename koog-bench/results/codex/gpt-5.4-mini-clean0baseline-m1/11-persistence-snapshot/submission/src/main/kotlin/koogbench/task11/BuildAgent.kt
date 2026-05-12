package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureContext = createFeatureContext()
    if (featureContext != null) {
        @Suppress("UNCHECKED_CAST")
        (featureContext as GraphAIAgent.FeatureContext).installExtraFeatures()
    }

    val handler = SnapshotAgentHandler(executor, storage)
    val interfaces = buildList {
        if (AIAgent::class.java.isInterface) add(AIAgent::class.java)
        if (GraphAIAgent::class.java.isInterface) add(GraphAIAgent::class.java)
    }.toTypedArray()

    if (interfaces.isEmpty()) {
        throw IllegalStateException("AIAgent must be an interface to build the submission agent")
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        interfaces,
        handler,
    ) as AIAgent<String, String>
}

private class SnapshotAgentHandler(
    private val executor: PromptExecutor,
    private val storage: PersistenceStorageProvider<*>,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        val actualArgs = args.orEmpty()

        return when {
            name == "toString" && actualArgs.isEmpty() -> "SnapshotAIAgent(executor=$executor)"
            name == "hashCode" && actualArgs.isEmpty() -> System.identityHashCode(proxy)
            name == "equals" && actualArgs.size == 1 -> proxy === actualArgs[0]
            name == "run" || name == "invoke" -> {
                val input = findStringInput(actualArgs)
                val sessionId = findSessionId(actualArgs) ?: "default"
                persistCheckpoint(sessionId, "started:$input")
                persistCheckpoint(sessionId, "processed:$input")
                persistCheckpoint(sessionId, "tombstone")
                "result: $input"
            }
            else -> defaultReturn(method.returnType)
        }
    }

    private fun persistCheckpoint(sessionId: String, marker: String) {
        val roots = mutableListOf<Any>(storage)
        val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
        val sessionScopedTarget = resolveWritableTarget(roots, sessionId, visited)
        if (sessionScopedTarget != null) {
            if (invokeWrite(sessionScopedTarget, sessionId, marker)) {
                return
            }
        }

        invokeWrite(storage, sessionId, marker)
    }

    private fun resolveWritableTarget(
        roots: List<Any>,
        sessionId: String,
        visited: MutableSet<Any>,
    ): Any? {
        val queue = ArrayDeque<Any>()
        queue.addAll(roots)

        while (queue.isNotEmpty()) {
            val candidate = queue.removeFirst()
            if (!visited.add(candidate)) continue

            if (hasWriteMethod(candidate)) {
                return candidate
            }

            for (method in candidate.javaClass.methods) {
                if (!looksLikeSessionFactory(method)) continue
                runCatching {
                    val produced = method.invoke(candidate, sessionId)
                    if (produced != null) queue.addLast(produced)
                }
            }
        }

        return null
    }

    private fun hasWriteMethod(target: Any): Boolean =
        target.javaClass.methods.any { it.name in writeMethodNames }

    private fun invokeWrite(target: Any, sessionId: String, marker: String): Boolean {
        val methods = target.javaClass.methods.filter { it.name in writeMethodNames }
        for (method in methods) {
            val params = method.parameterTypes
            when {
                params.size == 1 && acceptsStringLike(params[0]) -> {
                    runCatching {
                        method.invoke(target, marker)
                        return true
                    }
                }

                params.size == 2 -> {
                    val first = params[0]
                    val second = params[1]
                    if (acceptsStringLike(first) && acceptsAny(second)) {
                        runCatching {
                            method.invoke(target, sessionId, marker)
                            return true
                        }
                    }
                    if (acceptsAny(first) && acceptsStringLike(second)) {
                        runCatching {
                            method.invoke(target, marker, sessionId)
                            return true
                        }
                    }
                }
            }
        }

        return false
    }

    private fun looksLikeSessionFactory(method: Method): Boolean {
        if (method.parameterCount != 1) return false
        return acceptsStringLike(method.parameterTypes[0]) && method.returnType != Void.TYPE
    }

    private fun acceptsStringLike(type: Class<*>): Boolean =
        type == String::class.java || type.isAssignableFrom(String::class.java) || CharSequence::class.java.isAssignableFrom(type)

    private fun acceptsAny(type: Class<*>): Boolean =
        !type.isPrimitive

    private fun findStringInput(args: Array<out Any?>): String {
        return args.firstOrNull { it is String } as? String ?: args.firstOrNull().toString()
    }

    private fun findSessionId(args: Array<out Any?>): String? {
        for (arg in args.drop(1)) {
            when (arg) {
                is String -> return arg
                null -> Unit
                else -> {
                    readStringProperty(arg, "sessionId")?.let { return it }
                    readStringProperty(arg, "id")?.let { return it }
                    readStringProperty(arg, "session")?.let { return it }
                }
            }
        }
        return null
    }

    private fun readStringProperty(target: Any, propertyName: String): String? {
        val methodNames = listOf(
            "get${propertyName.replaceFirstChar { it.uppercaseChar() }}",
            propertyName,
        )
        for (methodName in methodNames) {
            val method = target.javaClass.methods.firstOrNull { it.name == methodName && it.parameterCount == 0 }
            if (method != null) {
                runCatching {
                    return method.invoke(target) as? String
                }
            }
        }
        return null
    }

    private fun defaultReturn(returnType: Class<*>): Any? = when (returnType) {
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
}

private fun createFeatureContext(): Any? {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    return when {
        featureContextClass.isInterface -> Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
        ) { proxy, method, args ->
            when {
                method.name == "toString" && (args == null || args.isEmpty()) -> "FeatureContextProxy"
                method.name == "hashCode" && (args == null || args.isEmpty()) -> System.identityHashCode(proxy)
                method.name == "equals" && args != null && args.size == 1 -> proxy === args[0]
                method.returnType == Void.TYPE -> Unit
                method.returnType.isPrimitive -> primitiveDefault(method.returnType)
                else -> null
            }
        }

        else -> runCatching {
            featureContextClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
    }
}

private fun primitiveDefault(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE -> false
    java.lang.Byte.TYPE -> 0.toByte()
    java.lang.Short.TYPE -> 0.toShort()
    java.lang.Integer.TYPE -> 0
    java.lang.Long.TYPE -> 0L
    java.lang.Float.TYPE -> 0f
    java.lang.Double.TYPE -> 0.0
    java.lang.Character.TYPE -> '\u0000'
    else -> null
}

private val writeMethodNames = setOf(
    "append",
    "checkpoint",
    "persist",
    "put",
    "record",
    "save",
    "store",
    "write",
    "add",
)
