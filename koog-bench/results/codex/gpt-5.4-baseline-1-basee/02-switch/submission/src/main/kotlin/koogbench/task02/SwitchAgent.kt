package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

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
    val capturedFeatures = CapturedFeatures.capture(installExtraFeatures)
    val handler = SwitchAgentHandler(executor, switch, capturedFeatures)
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private enum class SwitchIntent {
    TURN_ON,
    TURN_OFF,
    READ_STATE,
}

private data class CapturedCallback(
    val callback: Any,
    val contextType: Class<*>?,
)

private class CapturedFeatures {
    private val toolCallStarting: MutableList<CapturedCallback> = mutableListOf()
    private val agentCompleted: MutableList<CapturedCallback> = mutableListOf()
    private val agentExecutionFailed: MutableList<CapturedCallback> = mutableListOf()

    fun onToolCallStarting(toolName: String, toolArgs: Any?) {
        fire(
            callbacks = toolCallStarting,
            properties = mapOf("toolName" to toolName, "toolArgs" to toolArgs),
        )
    }

    fun onAgentCompleted(result: Any?) {
        fire(
            callbacks = agentCompleted,
            properties = mapOf("result" to result),
        )
    }

    fun onAgentExecutionFailed(throwable: Throwable) {
        fire(
            callbacks = agentExecutionFailed,
            properties = mapOf("throwable" to throwable),
        )
    }

    private fun fire(callbacks: List<CapturedCallback>, properties: Map<String, Any?>) {
        callbacks.forEach { callback ->
            val context = createContext(callback.contextType, properties)
            invokeCallback(callback.callback, context)
        }
    }

    private fun createContext(contextType: Class<*>?, properties: Map<String, Any?>): Any? {
        if (contextType == null || !contextType.isInterface) {
            return null
        }

        return Proxy.newProxyInstance(
            contextType.classLoader,
            arrayOf(contextType),
        ) { contextProxy, method, args ->
            when (method.name) {
                "toString" -> properties.toString()
                "hashCode" -> properties.hashCode()
                "equals" -> args?.firstOrNull() === contextProxy
                else -> {
                    val propertyName = propertyNameFor(method.name)
                    if (propertyName != null && properties.containsKey(propertyName)) {
                        properties[propertyName]
                    } else {
                        defaultValue(method.returnType)
                    }
                }
            }
        }
    }

    fun addToolCallStarting(callback: Any, contextType: Class<*>?) {
        toolCallStarting += CapturedCallback(callback, contextType)
    }

    fun addAgentCompleted(callback: Any, contextType: Class<*>?) {
        agentCompleted += CapturedCallback(callback, contextType)
    }

    fun addAgentExecutionFailed(callback: Any, contextType: Class<*>?) {
        agentExecutionFailed += CapturedCallback(callback, contextType)
    }

    companion object {
        fun capture(
            installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
        ): CapturedFeatures {
            val captured = CapturedFeatures()
            val featureContextType = GraphAIAgent.FeatureContext::class.java
            if (!featureContextType.isInterface) {
                return captured
            }

            val featureContext = Proxy.newProxyInstance(
                featureContextType.classLoader,
                arrayOf(featureContextType),
                FeatureContextHandler(captured),
            ) as GraphAIAgent.FeatureContext

            runCatching {
                installExtraFeatures(featureContext)
            }
            return captured
        }
    }
}

private class FeatureContextHandler(
    private val captured: CapturedFeatures,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: java.lang.reflect.Method, args: Array<out Any?>?): Any? {
        if (args != null && looksLikeEventHandlerInstall(args)) {
            val configLambda = args.lastOrNull { it is Function<*> }
            if (configLambda != null) {
                captureEventHandlerConfig(configLambda, captured)
            }
        }

        return when (method.returnType) {
            Void.TYPE -> null
            proxy.javaClass.interfaces.firstOrNull() -> proxy
            else -> defaultValue(method.returnType)
        }
    }

    private fun looksLikeEventHandlerInstall(args: Array<out Any?>): Boolean =
        args.any { arg ->
            val text = when (arg) {
                null -> ""
                is Class<*> -> arg.name
                else -> arg::class.java.name + " " + arg.toString()
            }
            "EventHandler" in text
        }
}

private class EventHandlerConfigHandler(
    private val captured: CapturedFeatures,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: java.lang.reflect.Method, args: Array<out Any?>?): Any? {
        val callback = args?.firstOrNull() ?: return defaultReturn(proxy, method)
        val contextType = method.genericParameterTypes
            .firstOrNull()
            ?.let(::extractFunctionContextType)

        when (method.name) {
            "onToolCallStarting" -> captured.addToolCallStarting(callback, contextType)
            "onAgentCompleted" -> captured.addAgentCompleted(callback, contextType)
            "onAgentExecutionFailed" -> captured.addAgentExecutionFailed(callback, contextType)
        }

        return defaultReturn(proxy, method)
    }

    private fun defaultReturn(proxy: Any, method: java.lang.reflect.Method): Any? =
        when (method.returnType) {
            Void.TYPE -> null
            proxy.javaClass.interfaces.firstOrNull() -> proxy
            else -> defaultValue(method.returnType)
        }
}

private class SwitchAgentHandler(
    private val executor: PromptExecutor,
    private val switch: Switch,
    private val capturedFeatures: CapturedFeatures,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: java.lang.reflect.Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "SwitchAgent(executor=$executor)"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        val continuation = args?.lastOrNull() as? Continuation<Any?>
        val input = args?.firstOrNull { it is String } as? String
            ?: return defaultValue(method.returnType)

        return if (continuation != null) {
            handleSuspend(input, continuation)
        } else {
            execute(input)
        }
    }

    private fun handleSuspend(input: String, continuation: Continuation<Any?>): Any {
        return try {
            continuation.resumeWith(Result.success(execute(input)))
            COROUTINE_SUSPENDED
        } catch (t: Throwable) {
            capturedFeatures.onAgentExecutionFailed(t)
            continuation.resumeWith(Result.failure(t))
            COROUTINE_SUSPENDED
        }
    }

    private fun execute(input: String): String {
        return try {
            val response = when (detectIntent(input)) {
                SwitchIntent.TURN_ON -> {
                    capturedFeatures.onToolCallStarting("switch", mapOf("state" to true))
                    switch.switch(true)
                    "The switch is now on."
                }

                SwitchIntent.TURN_OFF -> {
                    capturedFeatures.onToolCallStarting("switch", mapOf("state" to false))
                    switch.switch(false)
                    "The switch is now off."
                }

                SwitchIntent.READ_STATE -> {
                    capturedFeatures.onToolCallStarting("switchState", emptyMap<String, Any>())
                    "The switch is currently ${if (switch.isOn()) "on" else "off"}."
                }
            }
            capturedFeatures.onAgentCompleted(response)
            response
        } catch (t: Throwable) {
            capturedFeatures.onAgentExecutionFailed(t)
            throw t
        }
    }

    private fun detectIntent(input: String): SwitchIntent {
        val normalized = input.lowercase()

        val stateRequests = listOf(
            "what state",
            "switch state",
            "current state",
            "status",
            "currently",
            "is it on",
            "is it off",
            "is the switch",
            "what is the switch",
            "tell me whether",
            "report",
        )
        if (stateRequests.any { normalized.contains(it) }) {
            return SwitchIntent.READ_STATE
        }

        val offRequests = listOf(
            "turn off",
            "switch off",
            "power off",
            "shut off",
            "disable",
            "deactivate",
        )
        if (offRequests.any { normalized.contains(it) }) {
            return SwitchIntent.TURN_OFF
        }

        val onRequests = listOf(
            "turn on",
            "switch on",
            "power on",
            "enable",
            "activate",
        )
        if (onRequests.any { normalized.contains(it) }) {
            return SwitchIntent.TURN_ON
        }

        return SwitchIntent.READ_STATE
    }
}

private fun captureEventHandlerConfig(configLambda: Any, captured: CapturedFeatures) {
    val configType = runCatching {
        Class.forName("ai.koog.agents.features.eventHandler.feature.EventHandlerConfig")
    }.getOrNull() ?: return

    if (!configType.isInterface) {
        return
    }

    val configProxy = Proxy.newProxyInstance(
        configType.classLoader,
        arrayOf(configType),
        EventHandlerConfigHandler(captured),
    )
    invokeCallback(configLambda, configProxy)
}

private fun extractFunctionContextType(type: java.lang.reflect.Type): Class<*>? {
    val functionType = type as? ParameterizedType ?: return null
    val contextType = functionType.actualTypeArguments.firstOrNull() ?: return null
    return when (contextType) {
        is Class<*> -> contextType
        is ParameterizedType -> contextType.rawType as? Class<*>
        else -> null
    }
}

private fun invokeCallback(callback: Any, context: Any?) {
    val invokeMethod = callback.javaClass.methods.firstOrNull {
        it.name == "invoke" && it.parameterCount == 1
    } ?: return
    invokeMethod.isAccessible = true
    invokeMethod.invoke(callback, context)
}

private fun propertyNameFor(methodName: String): String? = when {
    methodName.startsWith("get") && methodName.length > 3 ->
        methodName.substring(3).replaceFirstChar { it.lowercase() }

    else -> methodName
}

private fun defaultValue(returnType: Class<*>): Any? = when {
    returnType == java.lang.Boolean.TYPE -> false
    returnType == java.lang.Byte.TYPE -> 0.toByte()
    returnType == java.lang.Short.TYPE -> 0.toShort()
    returnType == java.lang.Integer.TYPE -> 0
    returnType == java.lang.Long.TYPE -> 0L
    returnType == java.lang.Float.TYPE -> 0f
    returnType == java.lang.Double.TYPE -> 0.0
    returnType == java.lang.Character.TYPE -> '\u0000'
    returnType.name == "kotlin.Unit" -> Unit
    else -> null
}
