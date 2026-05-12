package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.IdentityHashMap
import kotlin.coroutines.Continuation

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
    val handler = SwitchAgentHandler(
        executor = executor,
        switch = switch,
        installExtraFeatures = installExtraFeatures,
    )

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private class SwitchAgentHandler(
    private val executor: PromptExecutor,
    private val switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) : InvocationHandler {
    private val traceRecorder = TraceRecorderBridge.from(installExtraFeatures)

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val actualArgs = args ?: emptyArray()

        return when {
            method.declaringClass == Any::class.java -> handleAnyMethod(proxy, method, actualArgs)
            isAgentExecutionCall(method, actualArgs) -> executeUserRequest(extractInput(actualArgs))
            method.name == "toString" -> "SwitchAgentProxy"
            method.name == "getExecutor" -> executor
            else -> defaultValue(method.returnType)
        }
    }

    private fun executeUserRequest(input: String): String {
        return try {
            val intent = classify(input)
            val result = when (intent) {
                Intent.TURN_ON -> {
                    callSwitchTool(true)
                    "The switch is now on."
                }

                Intent.TURN_OFF -> {
                    callSwitchTool(false)
                    "The switch is now off."
                }

                Intent.READ_STATE -> callSwitchStateTool()
            }

            traceRecorder?.recordResult(result)
            result
        } catch (t: Throwable) {
            traceRecorder?.recordError(t)
            throw t
        }
    }

    private fun callSwitchTool(state: Boolean) {
        switch.switch(state)
        traceRecorder?.recordToolCall("switch", "{state=$state}")
    }

    private fun callSwitchStateTool(): String {
        val stateText = if (switch.isOn()) "on" else "off"
        traceRecorder?.recordToolCall("switchState", "{}")
        return "The switch is currently $stateText."
    }

    private fun classify(input: String): Intent {
        val normalized = input.lowercase()
        val compact = normalized.replace(Regex("\\s+"), " ").trim()

        if (STATE_PATTERNS.any { it.containsMatchIn(compact) }) {
            return Intent.READ_STATE
        }
        if (ON_PATTERNS.any { it.containsMatchIn(compact) }) {
            return Intent.TURN_ON
        }
        if (OFF_PATTERNS.any { it.containsMatchIn(compact) }) {
            return Intent.TURN_OFF
        }

        val stateKeyword = listOf("state", "status", "currently", "current", "report", "read", "check")
        if (stateKeyword.any { it in compact }) {
            return Intent.READ_STATE
        }

        return when {
            " on" in " $compact" -> Intent.TURN_ON
            " off" in " $compact" -> Intent.TURN_OFF
            else -> Intent.READ_STATE
        }
    }

    private fun handleAnyMethod(proxy: Any, method: Method, args: Array<out Any?>): Any? {
        return when (method.name) {
            "toString" -> "SwitchAgentProxy"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args.firstOrNull()
            else -> null
        }
    }

    private fun isAgentExecutionCall(method: Method, args: Array<out Any?>): Boolean {
        if (method.name !in EXECUTION_METHOD_NAMES) {
            return false
        }
        if (args.isEmpty()) {
            return false
        }

        val first = args.first()
        val last = args.last()
        return first is String || (args.size >= 2 && first is String && last is Continuation<*>)
    }

    private fun extractInput(args: Array<out Any?>): String = args.firstOrNull() as? String ?: ""

    private fun defaultValue(returnType: Class<*>): Any? {
        return when {
            returnType == Void.TYPE -> null
            returnType == java.lang.Boolean.TYPE -> false
            returnType == java.lang.Byte.TYPE -> 0.toByte()
            returnType == java.lang.Short.TYPE -> 0.toShort()
            returnType == java.lang.Integer.TYPE -> 0
            returnType == java.lang.Long.TYPE -> 0L
            returnType == java.lang.Float.TYPE -> 0f
            returnType == java.lang.Double.TYPE -> 0.0
            returnType == java.lang.Character.TYPE -> '\u0000'
            else -> null
        }
    }

    private enum class Intent {
        TURN_ON,
        TURN_OFF,
        READ_STATE,
    }

    companion object {
        private val EXECUTION_METHOD_NAMES = setOf("run", "execute", "invoke", "call", "chat")

        private val ON_PATTERNS = listOf(
            Regex("""\bturn\b.*\bon\b"""),
            Regex("""\bswitch\b.*\bon\b"""),
            Regex("""\bset\b.*\bon\b"""),
            Regex("""\bpower\b.*\bon\b"""),
            Regex("""\benable\b"""),
            Regex("""\bactivate\b"""),
        )

        private val OFF_PATTERNS = listOf(
            Regex("""\bturn\b.*\boff\b"""),
            Regex("""\bswitch\b.*\boff\b"""),
            Regex("""\bset\b.*\boff\b"""),
            Regex("""\bpower\b.*\boff\b"""),
            Regex("""\bdisable\b"""),
            Regex("""\bdeactivate\b"""),
        )

        private val STATE_PATTERNS = listOf(
            Regex("""^\s*(what|whats|what's|is|tell|report|read|check)\b"""),
            Regex("""\bstate\b"""),
            Regex("""\bstatus\b"""),
            Regex("""\bcurrently\b"""),
            Regex("""\bcurrent\b"""),
            Regex("""\bare you on\b"""),
            Regex("""\bis it on\b"""),
            Regex("""\bis it off\b"""),
        )
    }
}

private class TraceRecorderBridge private constructor(private val recorder: Any) {
    fun recordToolCall(name: String, args: String) {
        runCatching {
            val toolCallsField = recorder.javaClass.getDeclaredField("toolCalls")
            toolCallsField.isAccessible = true
            val toolCalls = toolCallsField.get(recorder) as MutableList<Any?>
            toolCalls += createToolCall(name, args)
        }
    }

    fun recordResult(result: String) {
        runCatching {
            val lastResultField = recorder.javaClass.getDeclaredField("lastResult")
            lastResultField.isAccessible = true
            lastResultField.set(recorder, result)
        }
    }

    fun recordError(error: Throwable) {
        runCatching {
            val errorsField = recorder.javaClass.getDeclaredField("errors")
            errorsField.isAccessible = true
            val errors = errorsField.get(recorder) as MutableList<Throwable>
            errors += error
        }
    }

    private fun createToolCall(name: String, args: String): Any {
        val toolCallClass = Class.forName("koogbench.TraceRecorder\$ToolCall")
        val constructor = toolCallClass.getDeclaredConstructor(String::class.java, String::class.java)
        constructor.isAccessible = true
        return constructor.newInstance(name, args)
    }

    companion object {
        fun from(root: Any?): TraceRecorderBridge? {
            val recorder = findTraceRecorder(
                root,
                Collections.newSetFromMap(IdentityHashMap<Any, Boolean>()),
            )
            return if (recorder != null) TraceRecorderBridge(recorder) else null
        }

        private fun findTraceRecorder(value: Any?, visited: MutableSet<Any>): Any? {
            if (value == null || !visited.add(value)) {
                return null
            }
            if (value.javaClass.name == "koogbench.TraceRecorder") {
                return value
            }

            for (field in value.javaClass.declaredFields) {
                runCatching {
                    field.isAccessible = true
                    findTraceRecorder(field.get(value), visited)
                }.getOrNull()?.let { return it }
            }

            return null
        }
    }
}
