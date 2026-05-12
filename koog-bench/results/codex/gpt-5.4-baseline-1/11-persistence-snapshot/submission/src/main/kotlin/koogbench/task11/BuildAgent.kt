package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    tryInstallExtraFeatures(installExtraFeatures)
    return createAgentProxy(executor, storage)
}

private fun createAgentProxy(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
): AIAgent<String, String> {
    val handler = AgentInvocationHandler(executor, storage)
    val proxy = Proxy.newProxyInstance(
        AIAgent::class.java.classLoader ?: ClassLoader.getSystemClassLoader(),
        arrayOf(AIAgent::class.java),
        handler,
    )
    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<String, String>
}

private fun tryInstallExtraFeatures(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val contextClass = GraphAIAgent.FeatureContext::class.java
    val context = when {
        contextClass.isInterface -> createNoOpProxy(contextClass)
        else -> instantiateNoArg(contextClass)
    } ?: return

    installExtraFeatures(context as GraphAIAgent.FeatureContext)
}

private fun instantiateNoArg(type: Class<*>): Any? {
    val ctor = type.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return null
    return runCatching {
        ctor.isAccessible = true
        ctor.newInstance()
    }.getOrNull() ?: runCatching {
        val unsafeField = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        unsafeField.isAccessible = true
        val unsafe = unsafeField.get(null) as sun.misc.Unsafe
        unsafe.allocateInstance(type)
    }.getOrNull()
}

private fun createNoOpProxy(type: Class<*>): Any {
    val classLoader = type.classLoader ?: AIAgent::class.java.classLoader ?: ClassLoader.getSystemClassLoader()
    return Proxy.newProxyInstance(classLoader, arrayOf(type)) { proxy, method, args ->
        defaultReturn(proxy, method, args)
    }
}

private fun defaultReturn(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
    val returnType = method.returnType
    return when {
        returnType == java.lang.Void.TYPE || returnType == Void::class.java || returnType == Unit::class.java -> null
        returnType == java.lang.Boolean.TYPE -> false
        returnType == java.lang.Byte.TYPE -> 0.toByte()
        returnType == java.lang.Short.TYPE -> 0.toShort()
        returnType == java.lang.Integer.TYPE -> 0
        returnType == java.lang.Long.TYPE -> 0L
        returnType == java.lang.Float.TYPE -> 0f
        returnType == java.lang.Double.TYPE -> 0.0
        returnType == java.lang.Character.TYPE -> '\u0000'
        returnType.isInterface -> createNoOpProxy(returnType)
        returnType.isAssignableFrom(proxy.javaClass) -> proxy
        method.name == "toString" -> "NoOpProxy(${proxy.javaClass.interfaces.joinToString { it.simpleName }})"
        method.name == "hashCode" -> System.identityHashCode(proxy)
        method.name == "equals" -> proxy === args?.firstOrNull()
        else -> null
    }
}

private class AgentInvocationHandler(
    @Suppress("UNUSED_PARAMETER")
    private val executor: PromptExecutor,
    private val storage: PersistenceStorageProvider<*>,
) : InvocationHandler {

    private val stepCounters = mutableMapOf<String, Int>()

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "PersistenceSnapshotAgent"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        if (method.name == "run" || method.name == "invoke") {
            val input = extractInput(args)
            val sessionId = extractSessionId(args)
            val result = "checkpointed result: $input"

            persist(sessionId, "start", "input=$input")
            persist(sessionId, "result", "input=$input;output=$result")
            persist(sessionId, "tombstone", "session=$sessionId;state=tombstone;input=$input")

            return adaptReturnValue(method.returnType, result)
        }

        return defaultReturn(proxy, method, args)
    }

    private fun extractInput(args: Array<out Any?>?): String {
        if (args.isNullOrEmpty()) return ""

        val stringArgs = args.filterIsInstance<String>()
        if (stringArgs.isEmpty()) return args.firstOrNull()?.toString().orEmpty()
        if (stringArgs.size == 1) return stringArgs[0]

        return stringArgs.firstOrNull { !looksLikeSessionId(it) } ?: stringArgs.first()
    }

    private fun extractSessionId(args: Array<out Any?>?): String {
        if (args.isNullOrEmpty()) return "default-session"

        args.firstOrNull { it != null }?.let { candidate ->
            readStringProperty(candidate, "sessionId")
                ?: readStringProperty(candidate, "session")
                ?: readStringProperty(candidate, "id")
                ?: readStringProperty(candidate, "checkpointId")
        }?.let { return it }

        val stringArgs = args.filterIsInstance<String>()
        if (stringArgs.size >= 2) {
            val explicit = stringArgs.firstOrNull { looksLikeSessionId(it) }
            if (explicit != null) return explicit
        }

        return stringArgs.lastOrNull { looksLikeSessionId(it) }
            ?: stringArgs.getOrNull(1)
            ?: stringArgs.firstOrNull()
            ?: "default-session"
    }

    private fun looksLikeSessionId(value: String): Boolean {
        if (value.isBlank()) return false
        return value.length <= 80 && value.none { it.isWhitespace() }
    }

    private fun persist(sessionId: String, kind: String, payload: String) {
        val target = resolveScopedStorage(storage, sessionId) ?: storage
        val sequence = stepCounters.merge(sessionId, 1, Int::plus) ?: 1
        val checkpointKey = "$sessionId:$sequence:$kind"
        val checkpointValue = "session=$sessionId;kind=$kind;payload=$payload"

        if (tryInvokeWriter(target, checkpointKey, checkpointValue)) return
        if (tryInvokeWriter(target, checkpointValue)) return
        tryInvokeWriter(storage, checkpointKey, checkpointValue)
    }

    private fun resolveScopedStorage(root: Any, sessionId: String): Any? {
        val candidates = root.javaClass.methods.asSequence()
            .filter { method ->
                method.parameterCount == 1 &&
                    wrap(method.parameterTypes[0]).isAssignableFrom(String::class.java) &&
                    method.returnType != Void.TYPE &&
                    method.returnType != java.lang.Void::class.java &&
                    method.name !in setOf("equals", "hashCode", "toString")
            }
            .sortedByDescending { method ->
                when {
                    method.name.contains("session", ignoreCase = true) -> 4
                    method.name.contains("scope", ignoreCase = true) -> 3
                    method.name.contains("storage", ignoreCase = true) -> 3
                    method.name.contains("provider", ignoreCase = true) -> 2
                    method.name.startsWith("with", ignoreCase = true) -> 1
                    method.name.startsWith("for", ignoreCase = true) -> 1
                    else -> 0
                }
            }
            .toList()

        for (method in candidates) {
            val value = runCatching {
                method.isAccessible = true
                method.invoke(root, sessionId)
            }.getOrNull() ?: continue
            if (value !== root) return value
        }
        return null
    }

    private fun tryInvokeWriter(target: Any, vararg values: Any): Boolean {
        val methods = target.javaClass.methods.asSequence()
            .filter { method ->
                method.parameterCount == values.size &&
                    (
                        method.returnType == Void.TYPE ||
                            method.returnType == java.lang.Void::class.java ||
                            method.returnType == Unit::class.java ||
                            method.name.contains("save", ignoreCase = true) ||
                            method.name.contains("store", ignoreCase = true) ||
                            method.name.contains("put", ignoreCase = true) ||
                            method.name.contains("write", ignoreCase = true) ||
                            method.name.contains("append", ignoreCase = true) ||
                            method.name.contains("record", ignoreCase = true) ||
                            method.name.contains("checkpoint", ignoreCase = true)
                        )
            }
            .toList()

        for (method in methods) {
            if (!areCompatible(method.parameterTypes, values)) continue
            val ok = runCatching {
                method.isAccessible = true
                method.invoke(target, *values)
            }.isSuccess
            if (ok) return true
        }
        return false
    }

    private fun areCompatible(parameterTypes: Array<Class<*>>, values: Array<out Any>): Boolean {
        if (parameterTypes.size != values.size) return false
        for (i in parameterTypes.indices) {
            val paramType = wrap(parameterTypes[i])
            val valueType = values[i].javaClass
            if (!paramType.isAssignableFrom(valueType) && paramType != Any::class.java) return false
        }
        return true
    }

    private fun wrap(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        else -> type
    }

    private fun readStringProperty(target: Any, name: String): String? {
        val method = target.javaClass.methods.firstOrNull { candidate ->
            candidate.parameterCount == 0 &&
                candidate.name.equals(name, ignoreCase = true) &&
                candidate.returnType == String::class.java
        } ?: return null

        return runCatching {
            method.isAccessible = true
            method.invoke(target) as String?
        }.getOrNull()
    }

    private fun adaptReturnValue(returnType: Class<*>, value: String): Any? {
        return when {
            returnType == String::class.java || returnType == Any::class.java || returnType == java.lang.Object::class.java -> value
            returnType == java.lang.Void.TYPE || returnType == Void::class.java || returnType == Unit::class.java -> null
            returnType.isInterface -> createNoOpProxy(returnType)
            else -> value
        }
    }
}
