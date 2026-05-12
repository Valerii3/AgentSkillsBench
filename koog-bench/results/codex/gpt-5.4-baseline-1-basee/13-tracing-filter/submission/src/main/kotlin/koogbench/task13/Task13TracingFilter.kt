package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    invokeExtraFeaturesIfPossible(installExtraFeatures)

    val handler = InvocationHandler { _, method, args ->
        when {
            method.declaringClass == Any::class.java -> handleObjectMethod(method, args)
            looksLikeAgentExecution(method, args) -> runAgentCall(executor, llmTraceSink, args.orEmpty())
            else -> defaultValueFor(method.returnType)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private fun invokeExtraFeaturesIfPossible(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val contextClass = GraphAIAgent.FeatureContext::class.java
    if (!contextClass.isInterface) return

    val noopContext = Proxy.newProxyInstance(
        contextClass.classLoader,
        arrayOf(contextClass),
    ) { _, method, _ ->
        when (method.name) {
            "toString" -> "NoopFeatureContext"
            "hashCode" -> System.identityHashCode(contextClass)
            "equals" -> false
            else -> defaultValueFor(method.returnType)
        }
    }

    @Suppress("UNCHECKED_CAST")
    installExtraFeatures(noopContext as GraphAIAgent.FeatureContext)
}

private fun looksLikeAgentExecution(method: Method, args: Array<out Any?>?): Boolean {
    if (args.isNullOrEmpty()) return false
    val callArgs = args.filterNot { it is Continuation<*> }
    if (callArgs.size != 1 || callArgs.first() !is String) return false

    return method.name in setOf("run", "execute", "invoke", "answer", "process", "chat")
        || method.returnType == String::class.java
        || method.returnType == Any::class.java
}

private fun runAgentCall(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    args: Array<out Any?>,
): String {
    val input = args.first { it !is Continuation<*> } as String
    appendTrace(llmTraceSink, LlmCallStarting(input))
    val answer = executePrompt(executor, input)
    appendTrace(llmTraceSink, LlmCallCompleted(answer))
    return answer
}

private fun executePrompt(executor: PromptExecutor, input: String): String {
    val prompt = prompt("task13-tracing-filter") {
        user(input)
    }

    val methods = executor.javaClass.methods.sortedBy { methodPriority(it) }
    for (method in methods) {
        val result = runCatching {
            when {
                acceptsSingleArg(method, prompt) -> method.invoke(executor, prompt)
                acceptsSingleArg(method, input) -> method.invoke(executor, input)
                acceptsSuspendSingleArg(method, prompt) -> invokeSuspendBlocking(executor, method, prompt)
                acceptsSuspendSingleArg(method, input) -> invokeSuspendBlocking(executor, method, input)
                else -> null
            }
        }.getOrNull() ?: continue

        extractText(result)?.let { return it }
    }

    error("Unable to execute prompt with provided PromptExecutor")
}

private fun acceptsSingleArg(method: Method, arg: Any): Boolean =
    method.parameterTypes.size == 1 && method.parameterTypes[0].isAssignableFrom(arg.javaClass)

private fun acceptsSuspendSingleArg(method: Method, arg: Any): Boolean =
    method.parameterTypes.size == 2 &&
        method.parameterTypes[0].isAssignableFrom(arg.javaClass) &&
        Continuation::class.java.isAssignableFrom(method.parameterTypes[1])

private fun methodPriority(method: Method): String = when (method.name) {
    "execute" -> "0-${method.name}"
    "invoke" -> "1-${method.name}"
    else -> "9-${method.name}"
}

private fun invokeSuspendBlocking(target: Any, method: Method, arg: Any): Any? {
    val latch = CountDownLatch(1)
    val resultRef = AtomicReference<Result<Any?>>()

    val continuation = object : Continuation<Any?> {
        override val context: CoroutineContext = EmptyCoroutineContext

        override fun resumeWith(result: Result<Any?>) {
            resultRef.set(result)
            latch.countDown()
        }
    }

    try {
        val direct = method.invoke(target, arg, continuation)
        if (direct != kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
            resultRef.set(Result.success(direct))
            latch.countDown()
        }
    } catch (exception: InvocationTargetException) {
        resultRef.set(Result.failure(exception.targetException))
        latch.countDown()
    }

    check(latch.await(30, TimeUnit.SECONDS)) { "Timed out waiting for PromptExecutor" }
    return resultRef.get().getOrThrow()
}

private fun extractText(value: Any?): String? {
    when (value) {
        null -> return null
        is String -> return value
        is CharSequence -> return value.toString()
        is Iterable<*> -> {
            value.asSequence().mapNotNull(::extractText).lastOrNull()?.let { return it }
        }
        is Array<*> -> {
            value.asSequence().mapNotNull(::extractText).lastOrNull()?.let { return it }
        }
    }

    for (name in listOf("content", "text", "message", "assistantMessage", "result", "response", "output")) {
        readMember(value, name)?.let(::extractText)?.let { return it }
    }

    return value.toString().takeIf { it.isNotBlank() }
}

private fun readMember(instance: Any, name: String): Any? {
    runCatching {
        instance.javaClass.methods
            .firstOrNull { it.parameterCount == 0 && it.name.equals(name, ignoreCase = true) }
            ?.invoke(instance)
    }.getOrNull()?.let { return it }

    val getterName = "get${name.replaceFirstChar { it.uppercase() }}"
    runCatching {
        instance.javaClass.methods
            .firstOrNull { it.parameterCount == 0 && it.name == getterName }
            ?.invoke(instance)
    }.getOrNull()?.let { return it }

    runCatching {
        instance.javaClass.declaredFields
            .firstOrNull { it.name.equals(name, ignoreCase = true) }
            ?.apply { isAccessible = true }
            ?.get(instance)
    }.getOrNull()?.let { return it }

    return null
}

private fun handleObjectMethod(method: Method, args: Array<out Any?>?): Any? = when (method.name) {
    "toString" -> "Task13TracingFilterAgent"
    "hashCode" -> System.identityHashCode(method)
    "equals" -> args?.firstOrNull() === method
    else -> defaultValueFor(method.returnType)
}

private fun defaultValueFor(returnType: Class<*>): Any? = when {
    returnType == Void.TYPE -> null
    returnType == Boolean::class.javaPrimitiveType -> false
    returnType == Char::class.javaPrimitiveType -> '\u0000'
    returnType == Byte::class.javaPrimitiveType -> 0.toByte()
    returnType == Short::class.javaPrimitiveType -> 0.toShort()
    returnType == Int::class.javaPrimitiveType -> 0
    returnType == Long::class.javaPrimitiveType -> 0L
    returnType == Float::class.javaPrimitiveType -> 0f
    returnType == Double::class.javaPrimitiveType -> 0.0
    else -> null
}

private fun appendTrace(llmTraceSink: MutableList<FeatureMessage>, event: FeatureMessage) {
    llmTraceSink.add(event)
}

private data class LlmCallStarting(val input: String) : FeatureMessage

private data class LlmCallCompleted(val output: String) : FeatureMessage
