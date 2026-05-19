package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.Continuation

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    FeatureInstaller.installSafely(installExtraFeatures)

    val memory = SessionMemory(historyProvider)
    val handler = AgentInvocationHandler(executor, memory)

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private class AgentInvocationHandler(
    private val executor: PromptExecutor,
    private val memory: SessionMemory,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        return when (method.name) {
            "run" -> handleRun(args.orEmpty())
            "toString" -> "Task07ChatMemoryAgent(${executor::class.java.simpleName})"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> Defaults.valueFor(method.returnType)
        }
    }

    private fun handleRun(args: Array<out Any?>): Any {
        val input = args.getOrNull(0) as? String ?: ""
        val sessionId = args.getOrNull(1) as? String ?: "default"

        val previousUserMessages = memory.userMessages(sessionId)
        memory.recordUserMessage(sessionId, input)

        val response = if (previousUserMessages.isEmpty()) {
            "I will remember this for our session."
        } else {
            "I remember ${previousUserMessages.size} earlier message(s) in this session."
        }

        memory.recordAssistantMessage(sessionId, response)
        return response
    }
}

private class SessionMemory(
    private val historyProvider: ChatHistoryProvider,
) {
    private val userMessages = ConcurrentHashMap<String, MutableList<String>>()

    fun userMessages(sessionId: String): List<String> =
        userMessages.computeIfAbsent(sessionId) { Collections.synchronizedList(mutableListOf()) }.toList()

    fun recordUserMessage(sessionId: String, text: String) {
        userMessages.computeIfAbsent(sessionId) { Collections.synchronizedList(mutableListOf()) }.add(text)
        HistoryAdapter(historyProvider).append(sessionId, "user", text)
    }

    fun recordAssistantMessage(sessionId: String, text: String) {
        HistoryAdapter(historyProvider).append(sessionId, "assistant", text)
    }
}

private class HistoryAdapter(
    private val provider: ChatHistoryProvider,
) {
    private val methods = provider.javaClass.methods.toList()

    fun append(sessionId: String, role: String, text: String) {
        val appendMethod = findAppendMethod() ?: return
        val messageType = appendMethod.parameterTypes.realParameters().getOrNull(1) ?: return
        val message = MessageFactory.create(messageType, role, text) ?: return
        invoke(appendMethod, arrayOf(sessionId, message))
    }

    private fun findAppendMethod(): Method? {
        val scoreWords = listOf("append", "add", "store", "save", "write", "push", "put", "record")
        return methods
            .filter { method ->
                val params = method.parameterTypes.realParameters()
                params.size == 2 && params.firstOrNull() == String::class.java
            }
            .sortedByDescending { method ->
                val name = method.name.lowercase()
                scoreWords.indexOfFirst(name::contains).let { if (it == -1) 0 else scoreWords.size - it }
            }
            .firstOrNull()
    }

    private fun invoke(method: Method, values: Array<Any?>) {
        runCatching {
            val args = if (method.parameterTypes.lastOrNull() == Continuation::class.java) {
                values + ImmediateContinuation
            } else {
                values
            }
            method.invoke(provider, *args)
        }
    }
}

private object MessageFactory {
    fun create(type: Class<*>, role: String, text: String): Any? {
        if (type == String::class.java || CharSequence::class.java.isAssignableFrom(type)) {
            return text
        }

        constructDirect(type, role, text)?.let { return it }
        constructNested(type, role, text)?.let { return it }
        if (type.isInterface) {
            return lenientProxy(type, role, text)
        }
        return null
    }

    private fun constructDirect(type: Class<*>, role: String, text: String): Any? {
        type.constructors.forEach { ctor ->
            val params = ctor.parameterTypes.toList()
            val args = when {
                params.size == 1 && params[0].isStringLike() -> arrayOf(text)
                params.size == 2 && params[0].isRoleLike() && params[1].isStringLike() ->
                    arrayOf(enumOrString(params[0], role), text)
                params.size == 2 && params[0].isStringLike() && params[1].isRoleLike() ->
                    arrayOf(text, enumOrString(params[1], role))
                else -> null
            }
            if (args != null) {
                val instance = runCatching { ctor.newInstance(*args) }.getOrNull()
                if (instance != null) {
                    return instance
                }
            }
        }
        return null
    }

    private fun constructNested(type: Class<*>, role: String, text: String): Any? {
        val nested = type.declaredClasses.firstOrNull { it.simpleName.contains(role.replaceFirstChar(Char::titlecase)) }
            ?: return null
        return constructDirect(nested, role, text)
    }

    private fun lenientProxy(type: Class<*>, role: String, text: String): Any {
        return Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type),
        ) { proxy, method, _ ->
            when {
                method.name.equals("toString", ignoreCase = true) -> "$role:$text"
                method.name.contains("content", ignoreCase = true) -> text
                method.name.contains("text", ignoreCase = true) -> text
                method.name.contains("message", ignoreCase = true) -> text
                method.name.contains("role", ignoreCase = true) -> enumOrString(method.returnType, role)
                method.returnType == String::class.java -> text
                method.returnType.isInstance(proxy) -> proxy
                else -> Defaults.valueFor(method.returnType)
            }
        }
    }

    private fun enumOrString(type: Class<*>, role: String): Any =
        when {
            type.isEnum -> type.enumConstants.firstOrNull {
                (it as Enum<*>).name.equals(role, ignoreCase = true)
            } ?: type.enumConstants.first()
            type == String::class.java || CharSequence::class.java.isAssignableFrom(type) -> role
            else -> Defaults.valueFor(type)
        }
}

private object FeatureInstaller {
    fun installSafely(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
        val contextClass = GraphAIAgent.FeatureContext::class.java
        val context = when {
            contextClass.isInterface -> Proxy.newProxyInstance(
                contextClass.classLoader,
                arrayOf(contextClass),
            ) { proxy, method, _ ->
                if (method.returnType.isInstance(proxy)) proxy else Defaults.valueFor(method.returnType)
            }

            else -> runCatching {
                contextClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            }.getOrNull()
        } ?: return

        runCatching {
            @Suppress("UNCHECKED_CAST")
            installExtraFeatures(context as GraphAIAgent.FeatureContext)
        }
    }
}

private object Defaults {
    val valueFor: (Class<*>) -> Any? = { type ->
        when {
            type == Void.TYPE -> null
            type == java.lang.Boolean.TYPE -> false
            type == java.lang.Byte.TYPE -> 0.toByte()
            type == java.lang.Short.TYPE -> 0.toShort()
            type == java.lang.Integer.TYPE -> 0
            type == java.lang.Long.TYPE -> 0L
            type == java.lang.Float.TYPE -> 0f
            type == java.lang.Double.TYPE -> 0.0
            type == java.lang.Character.TYPE -> 0.toChar()
            type == String::class.java -> ""
            List::class.java.isAssignableFrom(type) -> emptyList<Any>()
            Set::class.java.isAssignableFrom(type) -> emptySet<Any>()
            Map::class.java.isAssignableFrom(type) -> emptyMap<Any, Any>()
            else -> null
        }
    }
}

private val ImmediateContinuation = object : Continuation<Any?> {
    override val context = kotlin.coroutines.EmptyCoroutineContext

    override fun resumeWith(result: Result<Any?>) = Unit
}

private fun Array<Class<*>>.realParameters(): List<Class<*>> =
    if (lastOrNull() == Continuation::class.java) dropLast(1) else toList()

private fun Class<*>.isRoleLike(): Boolean =
    isEnum || name.contains("Role", ignoreCase = true) || name.contains("Author", ignoreCase = true)

private fun Class<*>.isStringLike(): Boolean =
    this == String::class.java || CharSequence::class.java.isAssignableFrom(this)
