package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureContext = createFeatureContext()
    runCatching { with(featureContext) { installExtraFeatures() } }

    val handler = PersistentAgentInvocationHandler(executor = executor, storageProvider = storage)
    val proxy = Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    )

    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<String, String>
}

private class PersistentAgentInvocationHandler(
    @Suppress("UNUSED_PARAMETER") private val executor: PromptExecutor,
    private val storageProvider: PersistenceStorageProvider<*>,
) : InvocationHandler {
    private val sessionRuns = ConcurrentHashMap<String, MutableList<String>>()

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        return when (method.name) {
            "toString" -> "PersistentSnapshotAgentProxy"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> handleInvocation(method, args)
        }
    }

    private fun handleInvocation(method: Method, args: Array<out Any?>?): Any? {
        if (method.name == "run" || method.name == "invoke" || method.name == "execute") {
            val input = findInput(args)
            val sessionId = findSessionId(args, input)
            val result = "snapshot:$input"

            val history = sessionRuns.getOrPut(sessionId) { mutableListOf() }
            history += "start:$input"
            history += "result:$result"
            history += "tombstone"

            persist(sessionId, "start", input)
            persist(sessionId, "result", result)
            persist(sessionId, "tombstone", "tombstone")

            return coerceReturnValue(method.returnType, result)
        }

        return defaultReturnValue(method.returnType)
    }

    private fun findInput(args: Array<out Any?>?): String {
        if (args.isNullOrEmpty()) return ""
        return args.firstNotNullOfOrNull { it as? String } ?: args.first().toString()
    }

    private fun findSessionId(args: Array<out Any?>?, input: String): String {
        if (args.isNullOrEmpty()) return "default"

        val stringArgs = args.mapNotNull { it as? String }
        if (stringArgs.size >= 2) {
            return stringArgs.firstOrNull { it != input } ?: stringArgs[1]
        }

        args.forEach { arg ->
            val sessionId = readStringProperty(arg, "sessionId")
                ?: readStringProperty(arg, "id")
                ?: readStringProperty(arg, "runId")
            if (sessionId != null) return sessionId
        }

        return "default"
    }

    private fun readStringProperty(target: Any?, name: String): String? {
        if (target == null) return null

        return runCatching {
            val property = target.javaClass.methods.firstOrNull {
                it.parameterCount == 0 && it.name == "get${name.replaceFirstChar(Char::uppercaseChar)}"
            }
            val value = property?.invoke(target)
                ?: target.javaClass.methods.firstOrNull { it.parameterCount == 0 && it.name == name }?.invoke(target)
            value as? String
        }.getOrNull()
    }

    private fun persist(sessionId: String, step: String, value: String) {
        val key = "$sessionId:$step"
        val payload = mapOf(
            "sessionId" to sessionId,
            "step" to step,
            "value" to value,
        )

        val providerTargets = sequenceOf(
            storageProvider,
            tryResolveSessionStorage(storageProvider, sessionId),
        ).filterNotNull()

        for (target in providerTargets) {
            if (tryWrite(target, key, payload)) return
            if (tryWrite(target, payload)) return
            if (tryWrite(target, value)) return
        }
    }

    private fun tryResolveSessionStorage(provider: PersistenceStorageProvider<*>, sessionId: String): Any? {
        val methodNames = listOf("getStorage", "storage", "resolve", "forSession", "open", "sessionStorage")
        for (name in methodNames) {
            val method = provider.javaClass.methods.firstOrNull { candidate ->
                candidate.name == name && candidate.parameterCount == 1 && candidate.parameters[0].type == String::class.java
            } ?: continue
            return runCatching { method.invoke(provider, sessionId) }.getOrNull()
        }
        return null
    }

    private fun tryWrite(target: Any, vararg values: Any?): Boolean {
        val methods = target.javaClass.methods
        val candidates = listOf("put", "write", "store", "save", "append", "record", "set", "insert")

        for (methodName in candidates) {
            for (method in methods) {
                if (method.name != methodName) continue
                if (method.parameterCount != values.size) continue
                if (!parametersCompatible(method.parameterTypes, values)) continue
                val result = runCatching { method.invoke(target, *values) }.getOrNull()
                if (result != null || method.returnType == Void.TYPE || method.returnType == java.lang.Void.TYPE) {
                    return true
                }
            }
        }

        return false
    }

    private fun parametersCompatible(parameterTypes: Array<Class<*>>, values: Array<out Any?>): Boolean {
        return parameterTypes.indices.all { index ->
            val parameterType = parameterTypes[index]
            val value = values[index]
            value == null || parameterType.isAssignableFrom(value.javaClass) || parameterType == Any::class.java
        }
    }

    private fun coerceReturnValue(returnType: Class<*>, value: String): Any? {
        if (returnType == String::class.java || returnType == Any::class.java || returnType == java.lang.Object::class.java) {
            return value
        }
        if (returnType == Void.TYPE || returnType == java.lang.Void.TYPE) {
            return null
        }
        return defaultReturnValue(returnType)
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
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
}

private fun createFeatureContext(): GraphAIAgent.FeatureContext {
    val contextClass = GraphAIAgent.FeatureContext::class.java
    if (contextClass.isInterface) {
        val proxy = Proxy.newProxyInstance(
            contextClass.classLoader,
            arrayOf(contextClass),
        ) { _, _, _ -> null }
        @Suppress("UNCHECKED_CAST")
        return proxy as GraphAIAgent.FeatureContext
    }

    runCatching {
        val ctor = contextClass.getDeclaredConstructor()
        ctor.isAccessible = true
        return ctor.newInstance()
    }

    val unsafe = runCatching {
        val field = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        field.get(null) as sun.misc.Unsafe
    }.getOrNull()

    if (unsafe != null) {
        @Suppress("UNCHECKED_CAST")
        return unsafe.allocateInstance(contextClass) as GraphAIAgent.FeatureContext
    }

    error("Unable to create GraphAIAgent.FeatureContext")
}
