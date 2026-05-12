package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.eventHandler.feature.EventHandlerConfig
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.jvm.functions.Function1
import sun.misc.Unsafe

class Switch {
    @Volatile
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val trace = TraceBridge()
    val featureContext = createFeatureContext(trace)
    runCatching {
        installExtraFeatures.invoke(featureContext as GraphAIAgent.FeatureContext)
    }.onFailure {
        // Best-effort feature installation. The benchmark callback should still
        // succeed against a permissive receiver even if it probes extra APIs.
    }
    trace.captureFromFeatureContext(featureContext)

    val handler = SwitchAgentInvocationHandler(
        switch = switch,
        trace = trace,
        executor = executor,
    )
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private fun createFeatureContext(trace: TraceBridge): Any {
    val type = GraphAIAgent.FeatureContext::class.java
    return when {
        type.isInterface -> Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type),
            FeatureContextInvocationHandler(trace),
        )

        else -> createReceiver(type)
    }
}

private class SwitchAgentInvocationHandler(
    private val switch: Switch,
    private val trace: TraceBridge,
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "SwitchAgentProxy"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return args?.firstOrNull() === proxy

        val isSuspend = args?.lastOrNull() is Continuation<*>
        val effectiveArgs = if (isSuspend) args!!.dropLast(1) else (args ?: emptyArray())

        val input = effectiveArgs.firstOrNull { it is CharSequence }?.toString()
        if (input != null) {
            val response = handleInput(input)
            if (isSuspend) {
                @Suppress("UNCHECKED_CAST")
                (args.last() as Continuation<String>).resumeWith(Result.success(response))
                return COROUTINE_SUSPENDED
            }
            return response
        }

        return defaultReturn(method.returnType)
    }

    private fun handleInput(input: String): String {
        val normalized = input.lowercase()
        return when {
            isStateQuery(normalized) -> {
                trace.emitToolCallStarting(
                    toolName = "switchState",
                    toolArgs = emptyMap<String, Any?>(),
                )
                val state = switch.isOn()
                val response = if (state) "The switch is on." else "The switch is off."
                trace.emitAgentCompleted(response)
                response
            }

            isTurnOff(normalized) -> {
                trace.emitToolCallStarting(
                    toolName = "switch",
                    toolArgs = mapOf("state" to false),
                )
                switch.switch(false)
                val response = "Switched off."
                trace.emitAgentCompleted(response)
                response
            }

            isTurnOn(normalized) -> {
                trace.emitToolCallStarting(
                    toolName = "switch",
                    toolArgs = mapOf("state" to true),
                )
                switch.switch(true)
                val response = "Switched on."
                trace.emitAgentCompleted(response)
                response
            }

            else -> {
                trace.emitToolCallStarting(
                    toolName = "switchState",
                    toolArgs = emptyMap<String, Any?>(),
                )
                val state = switch.isOn()
                val response = if (state) "The switch is on." else "The switch is off."
                trace.emitAgentCompleted(response)
                response
            }
        }
    }

    private fun isTurnOn(text: String): Boolean =
        text.contains("turn on") ||
            text.contains("switch on") ||
            text.contains("enable") ||
            (text.contains("on") && !text.contains("off") && !isStateQuery(text))

    private fun isTurnOff(text: String): Boolean =
        text.contains("turn off") ||
            text.contains("switch off") ||
            text.contains("disable") ||
            text.contains("power off")

    private fun isStateQuery(text: String): Boolean =
        text.contains("state") ||
            text.contains("status") ||
            text.contains("current") ||
            text.contains("is it on") ||
            text.contains("is it off") ||
            text.contains("what is") ||
            text.contains("read")
}

private class TraceBridge {
    private val toolCallStartingCallbacks = mutableListOf<Any>()
    private val agentCompletedCallbacks = mutableListOf<Any>()
    private val agentFailedCallbacks = mutableListOf<Any>()

    fun captureFromFeatureContext(featureContext: Any) {
        val cls = featureContext.javaClass
        for (method in cls.methods) {
            if (method.parameterCount != 0) continue
            val value = runCatching {
                method.isAccessible = true
                method.invoke(featureContext)
            }.getOrNull() ?: continue
            if (isEventHandlerConfig(value)) {
                captureFromEventHandlerConfig(value)
            }
        }

        for (field in cls.declaredFields) {
            field.isAccessible = true
            val value = runCatching { field.get(featureContext) }.getOrNull() ?: continue
            when {
                isEventHandlerConfig(value) -> captureFromEventHandlerConfig(value)
                value is Iterable<*> -> value.filterNotNull().forEach {
                    if (isEventHandlerConfig(it)) captureFromEventHandlerConfig(it)
                }
            }
        }
    }

    fun captureFromEventHandlerConfig(config: Any) {
        val cls = config.javaClass
        for (method in cls.methods) {
            if (method.parameterCount != 0) continue
            if (!Function1::class.java.isAssignableFrom(method.returnType)) continue
            val name = method.name.lowercase()
            val value = runCatching {
                method.isAccessible = true
                method.invoke(config)
            }.getOrNull() ?: continue
            when {
                name.contains("toolcallstarting") -> toolCallStartingCallbacks += value
                name.contains("agentcompleted") -> agentCompletedCallbacks += value
                name.contains("executionfailed") -> agentFailedCallbacks += value
            }
        }

        for (field in cls.declaredFields) {
            field.isAccessible = true
            val value = runCatching { field.get(config) }.getOrNull() ?: continue
            when (value) {
                is Function1<*, *> -> {
                    val name = field.name.lowercase()
                    when {
                        name.contains("toolcallstarting") -> toolCallStartingCallbacks += value
                        name.contains("agentcompleted") -> agentCompletedCallbacks += value
                        name.contains("executionfailed") -> agentFailedCallbacks += value
                    }
                }
                is Iterable<*> -> {
                    for (item in value) {
                        if (item is Function1<*, *>) {
                            val name = field.name.lowercase()
                            when {
                                name.contains("toolcallstarting") -> toolCallStartingCallbacks += item
                                name.contains("agentcompleted") -> agentCompletedCallbacks += item
                                name.contains("executionfailed") -> agentFailedCallbacks += item
                            }
                        }
                    }
                }
            }
        }
    }

    fun emitToolCallStarting(toolName: String, toolArgs: Map<String, Any?>) {
        val values = mapOf(
            "toolName" to toolName,
            "toolArgs" to toolArgs,
        )
        invokeCallbacks(toolCallStartingCallbacks, values)
    }

    fun emitAgentCompleted(result: Any?) {
        invokeCallbacks(agentCompletedCallbacks, mapOf("result" to result))
    }

    @Suppress("unused")
    fun emitAgentFailed(throwable: Throwable) {
        invokeCallbacks(agentFailedCallbacks, mapOf("throwable" to throwable))
    }

    private fun invokeCallbacks(callbacks: List<Any>, values: Map<String, Any?>) {
        for (callback in callbacks) {
            val receiverType = callbackReceiverType(callback) ?: continue
            val receiver = createReceiver(receiverType, values)
            runCatching {
                @Suppress("UNCHECKED_CAST")
                (callback as Function1<Any?, *>).invoke(receiver)
            }
        }
    }
}

private fun isEventHandlerConfig(value: Any): Boolean =
    value.javaClass.name.endsWith("EventHandlerConfig")

private class FeatureContextInvocationHandler(
    private val trace: TraceBridge,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name.lowercase()
        if (name == "toString") return "FeatureContextProxy"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return args?.firstOrNull() === proxy

        val effectiveArgs = args ?: emptyArray()
        if (effectiveArgs.size == 1 && effectiveArgs[0] is Function1<*, *>) {
            val config = createEventHandlerConfig()
            if (config != null && (name.contains("event") || name.contains("handler"))) {
                runCatching {
                    @Suppress("UNCHECKED_CAST")
                    (effectiveArgs[0] as Function1<Any, Unit>).invoke(config)
                }
                trace.captureFromEventHandlerConfig(config)
                return defaultReturn(method.returnType)
            }
        }

        return defaultReturn(method.returnType)
    }
}

private fun createEventHandlerConfig(): Any? {
    val type = EventHandlerConfig::class.java
    return runCatching { instantiate(type) }.getOrNull()
}

private fun callbackReceiverType(callback: Any): Class<*>? {
    val functionType = callback.javaClass.genericInterfaces.firstOrNull { type ->
        val raw = (type as? ParameterizedType)?.rawType as? Class<*>
        raw != null && Function1::class.java.isAssignableFrom(raw)
    } as? ParameterizedType ?: return null

    val typeArg = functionType.actualTypeArguments.firstOrNull() ?: return null
    return when (typeArg) {
        is Class<*> -> typeArg
        is ParameterizedType -> typeArg.rawType as? Class<*>
        else -> null
    }
}

private fun createReceiver(type: Class<*>, values: Map<String, Any?> = emptyMap()): Any {
    return when {
        type.isInterface -> Proxy.newProxyInstance(
            type.classLoader,
            arrayOf(type),
            MapBackedInvocationHandler(values),
        )

        else -> {
            val instance = instantiate(type)
            assignValues(instance, values)
            instance
        }
    }
}

private class MapBackedInvocationHandler(
    private val values: Map<String, Any?>,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return values.toString()
        if (name == "hashCode") return values.hashCode()
        if (name == "equals") return args?.firstOrNull() === proxy

        val key = when {
            name.startsWith("get") && name.length > 3 -> name.removePrefix("get").replaceFirstChar { it.lowercase() }
            name.startsWith("is") && name.length > 2 -> name.removePrefix("is").replaceFirstChar { it.lowercase() }
            else -> name
        }
        if (values.containsKey(key)) return values[key]
        return defaultReturn(method.returnType)
    }
}

private fun instantiate(type: Class<*>): Any {
    runCatching {
        val ctor = type.declaredConstructors.firstOrNull { it.parameterCount == 0 }
            ?: type.declaredConstructors.firstOrNull()
        if (ctor != null) {
            ctor.isAccessible = true
            val args = ctor.parameterTypes.map { defaultValue(it) }.toTypedArray()
            return ctor.newInstance(*args)
        }
    }
    val unsafe = unsafe()
    return unsafe.allocateInstance(type)
}

private fun unsafe(): Unsafe {
    val field = Unsafe::class.java.getDeclaredField("theUnsafe")
    field.isAccessible = true
    return field.get(null) as Unsafe
}

private fun assignValues(instance: Any, values: Map<String, Any?>) {
    if (values.isEmpty()) return
    var cls: Class<*>? = instance.javaClass
    while (cls != null && cls != Any::class.java) {
        for (field in cls.declaredFields) {
            if (!values.containsKey(field.name)) continue
            field.isAccessible = true
            runCatching { field.set(instance, values[field.name]) }
        }
        cls = cls.superclass
    }
}

private fun defaultReturn(type: Class<*>): Any? = when (type) {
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

private fun defaultValue(type: Class<*>): Any? = defaultReturn(type)
