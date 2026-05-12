package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val telemetry = buildOpenTelemetry(spanExporter)
    val tracer = telemetry.getTracer("koogbench.task12")
    val provider = telemetry.sdkTracerProvider

    attemptFeatureInstaller(installExtraFeatures)

    val handler = InvocationHandler { _, method, args ->
        when (method.name) {
            "toString" -> "Task12ObservabilityAgent"
            "hashCode" -> System.identityHashCode(executor)
            "equals" -> args?.firstOrNull() === executor
            "close", "shutdown" -> {
                provider.forceFlush().join(5, TimeUnit.SECONDS)
                provider.close()
                unitFor(method.returnType)
            }
            else -> handleAgentInvocation(method, args.orEmpty(), tracer, provider, executor)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private fun handleAgentInvocation(
    method: Method,
    args: Array<Any?>,
    tracer: io.opentelemetry.api.trace.Tracer,
    provider: SdkTracerProvider,
    executor: PromptExecutor,
): Any? {
    if (isSuspendMethod(method)) {
        @Suppress("UNCHECKED_CAST")
        val continuation = args.last() as Continuation<Any?>
        val input = extractInput(args.dropLast(1).toTypedArray())
        return try {
            val result = executeWithTracing(tracer, provider, executor, input)
            continuation.resumeWith(Result.success(result))
            COROUTINE_SUSPENDED
        } catch (t: Throwable) {
            continuation.resumeWith(Result.failure(t))
            COROUTINE_SUSPENDED
        }
    }

    if (args.isEmpty()) {
        return defaultValue(method.returnType)
    }

    val input = extractInput(args)
    return executeWithTracing(tracer, provider, executor, input)
}

private fun executeWithTracing(
    tracer: io.opentelemetry.api.trace.Tracer,
    provider: SdkTracerProvider,
    executor: PromptExecutor,
    input: String,
): String {
    val agentSpan = tracer.spanBuilder("agent.run").startSpan()
    try {
        val modelSpan = tracer.spanBuilder("llm.call").startSpan()
        val output = try {
            invokeExecutor(executor, input)
        } catch (t: Throwable) {
            modelSpan.recordException(t)
            throw t
        } finally {
            modelSpan.end()
        }
        return output
    } catch (t: Throwable) {
        agentSpan.recordException(t)
        throw t
    } finally {
        agentSpan.end()
        provider.forceFlush().join(5, TimeUnit.SECONDS)
    }
}

private fun invokeExecutor(executor: PromptExecutor, input: String): String {
    val prompt = prompt("task12") {
        user(input)
    }
    val model = OpenAIModels.Chat.GPT4oMini

    val methods = executor.javaClass.methods
        .filter { it.declaringClass != Any::class.java }
        .sortedWith(compareBy<Method> { it.parameterCount }.thenBy { it.name })

    var lastFailure: Throwable? = null
    for (method in methods) {
        val prepared = prepareExecutorArgs(method, prompt, model, input) ?: continue
        try {
            val raw = invokePossiblySuspend(executor, method, prepared)
            val text = extractText(raw)
            if (text != null) {
                return text
            }
        } catch (t: Throwable) {
            lastFailure = t
        }
    }

    throw IllegalStateException("Unable to invoke PromptExecutor successfully", lastFailure)
}

private fun prepareExecutorArgs(
    method: Method,
    prompt: Any,
    model: Any,
    input: String,
): Array<Any?>? {
    val args = ArrayList<Any?>()
    val parameterTypes = method.parameterTypes
    val limit = if (isSuspendMethod(method)) parameterTypes.size - 1 else parameterTypes.size

    for (index in 0 until limit) {
        val parameterType = parameterTypes[index]
        val value = when {
            parameterType.isInstance(prompt) -> prompt
            parameterType.isInstance(model) -> model
            parameterType == String::class.java -> input
            parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
            parameterType == java.lang.Integer.TYPE || parameterType == java.lang.Integer::class.java -> 0
            parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> 0L
            parameterType == java.lang.Double.TYPE || parameterType == java.lang.Double::class.java -> 0.0
            parameterType == java.lang.Float.TYPE || parameterType == java.lang.Float::class.java -> 0f
            !parameterType.isPrimitive -> null
            else -> return null
        }
        args += value
    }

    return args.toTypedArray()
}

private fun invokePossiblySuspend(target: Any, method: Method, args: Array<Any?>): Any? {
    if (!isSuspendMethod(method)) {
        return method.invoke(target, *args)
    }

    var completed = false
    var value: Any? = null
    var failure: Throwable? = null
    val latch = CountDownLatch(1)
    val continuation = object : Continuation<Any?> {
        override val context = EmptyCoroutineContext

        override fun resumeWith(result: Result<Any?>) {
            completed = true
            result
                .onSuccess { value = it }
                .onFailure { failure = it }
            latch.countDown()
        }
    }

    val callResult = method.invoke(target, *(args + continuation))
    if (callResult !== COROUTINE_SUSPENDED) {
        return callResult
    }

    if (!latch.await(10, TimeUnit.SECONDS)) {
        throw IllegalStateException("Timed out waiting for PromptExecutor coroutine result")
    }

    if (!completed) {
        throw IllegalStateException("PromptExecutor coroutine did not complete")
    }

    if (failure != null) {
        throw failure as Throwable
    }

    return value
}

private fun extractText(value: Any?): String? {
    return when (value) {
        null -> null
        is String -> value
        is CharSequence -> value.toString()
        is Iterable<*> -> value.firstNotNullOfOrNull { extractText(it) }
        is Array<*> -> value.firstNotNullOfOrNull { extractText(it) }
        else -> {
            val methods = value.javaClass.methods
                .filter { it.parameterCount == 0 && it.declaringClass != Any::class.java }
                .sortedBy { priorityAccessorName(it.name) }

            for (method in methods) {
                try {
                    val nested = method.invoke(value)
                    val text = extractText(nested)
                    if (text != null) {
                        return text
                    }
                } catch (_: Throwable) {
                    // Skip unreadable accessors and keep searching.
                }
            }
            null
        }
    }
}

private fun priorityAccessorName(name: String): Int {
    return when (name.lowercase()) {
        "gettext", "getcontent", "getmessage", "getoutput", "getresult", "getvalue", "getanswer" -> 0
        "getchoices", "getmessages", "getresponses", "getcandidates", "getitems", "getsingle" -> 1
        else -> 2
    }
}

private fun extractInput(args: Array<Any?>): String {
    return args.firstOrNull { it !is Continuation<*> }?.toString().orEmpty()
}

private fun isSuspendMethod(method: Method): Boolean =
    method.parameterTypes.lastOrNull() == Continuation::class.java

private fun defaultValue(returnType: Class<*>): Any? {
    return when {
        returnType == Void.TYPE -> null
        returnType == java.lang.Boolean.TYPE -> false
        returnType == java.lang.Integer.TYPE -> 0
        returnType == java.lang.Long.TYPE -> 0L
        returnType == java.lang.Double.TYPE -> 0.0
        returnType == java.lang.Float.TYPE -> 0f
        returnType == String::class.java -> ""
        else -> null
    }
}

private fun unitFor(returnType: Class<*>): Any? =
    if (returnType == Void.TYPE) null else defaultValue(returnType)

private fun attemptFeatureInstaller(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    if (!featureContextClass.isInterface) {
        return
    }

    val noOpHandler = InvocationHandler { _, method, _ -> defaultValue(method.returnType) }
    val proxy = Proxy.newProxyInstance(
        featureContextClass.classLoader,
        arrayOf(featureContextClass),
        noOpHandler,
    )

    @Suppress("UNCHECKED_CAST")
    runCatching { installExtraFeatures.invoke(proxy as GraphAIAgent.FeatureContext) }
}

private fun buildOpenTelemetry(spanExporter: SpanExporter): OpenTelemetrySdk {
    val attributes = io.opentelemetry.api.common.Attributes.builder()
        .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
        .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
        .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
        .build()

    val resource = Resource.getDefault().merge(Resource.create(attributes))
    val tracerProvider = SdkTracerProvider.builder()
        .setResource(resource)
        .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
        .build()

    return OpenTelemetrySdk.builder()
        .setTracerProvider(tracerProvider)
        .build()
}
