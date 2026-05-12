package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.dsl.prompt
import java.lang.reflect.Constructor

private const val PAYMENT_TOOL_NAME = "payment_status"

private val PAYMENT_STATUSES = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private const val SYSTEM_PROMPT = """
You answer questions about payment status.
When the user mentions a transaction ID, look up the status using the payment_status tool.
Reply in natural language and include the status in your answer.
If the transaction ID is unknown, reply with a natural language response that includes Cannot find.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = createAgentConfig(executor)
    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        registerPaymentTool()
    }

    return instantiateGraphAgent(executor, config, featureInstaller)
}

private fun createAgentConfig(executor: PromptExecutor): Any? {
    val promptValue = prompt("payment-status") {
        system(SYSTEM_PROMPT.trimIndent())
    }
    val modelValue = extractModel(executor) ?: return null

    return createInstanceByTypes(
        target = ai.koog.agents.core.agent.config.AIAgentConfig::class.java,
        candidates = listOf(promptValue, modelValue, 20),
    )
}

private fun instantiateGraphAgent(
    executor: PromptExecutor,
    config: Any?,
    installer: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphClass = GraphAIAgent::class.java
    val candidates = buildList {
        addAll(graphClass.declaredConstructors)
        addAll(graphClass.constructors)
    }.filterNot { constructor ->
        constructor.parameterTypes.any { it.name.contains("DefaultConstructorMarker") || it.name.startsWith("kotlin.jvm.internal") }
    }.distinctBy { constructorSignature(it) }

    for (constructor in candidates) {
        val instance = tryInvokeConstructor(constructor, executor, config, installer)
        if (instance is AIAgent<*, *>) {
            if (constructor.parameterTypes.none { isFunctionType(it, arity = 1) }) {
                installFeaturesIfNeeded(instance, installer)
            }
            return instance as AIAgent<String, String>
        }
    }

    val companion = runCatching {
        graphClass.declaredFields.firstOrNull { it.name == "Companion" }?.apply { isAccessible = true }?.get(null)
    }.getOrNull()
    if (companion != null) {
        for (method in companion.javaClass.methods + companion.javaClass.declaredMethods) {
            if (!method.name.equals("invoke", ignoreCase = true) &&
                !method.name.equals("build", ignoreCase = true) &&
                !method.name.equals("create", ignoreCase = true) &&
                !method.name.equals("agent", ignoreCase = true) &&
                !method.name.equals("graphAIAgent", ignoreCase = true)
            ) {
                continue
            }
            val instance = tryInvokeMethod(method, companion, executor, config, installer)
            if (instance is AIAgent<*, *>) {
                if (method.parameterTypes.none { isFunctionType(it, arity = 1) }) {
                    installFeaturesIfNeeded(instance, installer)
                }
                return instance as AIAgent<String, String>
            }
        }
    }

    error("Unable to instantiate GraphAIAgent with the available Koog API surface.")
}

private fun installFeaturesIfNeeded(
    agent: AIAgent<String, String>,
    installer: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val methods = agent.javaClass.methods + agent.javaClass.declaredMethods
    for (method in methods) {
        if (!method.name.contains("feature", ignoreCase = true) &&
            !method.name.contains("install", ignoreCase = true) &&
            !method.name.contains("configure", ignoreCase = true)
        ) {
            continue
        }
        val success = runCatching {
            method.isAccessible = true
            val args = buildArguments(method.parameterTypes, null, null, installer)
            if (args != null) {
                method.invoke(agent, *args)
            } else {
                throw IllegalArgumentException("No compatible arguments")
            }
        }.isSuccess
        if (success) {
            return
        }
    }
}

private fun GraphAIAgent.FeatureContext.registerPaymentTool() {
    val context = this
    val regularLookup: (String) -> String = ::paymentStatusLookup
    val suspendLookup: suspend (String) -> String = ::paymentStatusLookupSuspend

    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    for (method in methods) {
        if (!method.name.contains("tool", ignoreCase = true) &&
            !method.name.contains("function", ignoreCase = true)
        ) {
            continue
        }

        val parameterTypes = method.parameterTypes
        val args = when {
            parameterTypes.size == 2 &&
                parameterTypes[0] == String::class.java &&
                isFunctionType(parameterTypes[1], arity = 1) ->
                arrayOf(PAYMENT_TOOL_NAME, regularLookup)

            parameterTypes.size == 3 &&
                parameterTypes[0] == String::class.java &&
                parameterTypes[1] == String::class.java &&
                isFunctionType(parameterTypes[2], arity = 1) ->
                arrayOf(PAYMENT_TOOL_NAME, "Looks up payment status for a transaction ID.", regularLookup)

            parameterTypes.size == 2 &&
                parameterTypes[0] == String::class.java &&
                isFunctionType(parameterTypes[1], arity = 2) ->
                arrayOf(PAYMENT_TOOL_NAME, suspendLookup)

            parameterTypes.size == 3 &&
                parameterTypes[0] == String::class.java &&
                parameterTypes[1] == String::class.java &&
                isFunctionType(parameterTypes[2], arity = 2) ->
                arrayOf(PAYMENT_TOOL_NAME, "Looks up payment status for a transaction ID.", suspendLookup)

            else -> continue
        }

        runCatching {
            method.isAccessible = true
            method.invoke(context, *args)
        }.onSuccess {
            return
        }
    }

    error("Unable to register the payment_status tool through the available Koog API surface.")
}

private fun paymentStatusLookup(transactionId: String): String =
    PAYMENT_STATUSES[transactionId] ?: "Cannot find"

private suspend fun paymentStatusLookupSuspend(transactionId: String): String =
    PAYMENT_STATUSES[transactionId] ?: "Cannot find"

private fun tryInvokeConstructor(
    constructor: Constructor<*>,
    executor: PromptExecutor,
    config: Any?,
    installer: GraphAIAgent.FeatureContext.() -> Unit,
): Any? = runCatching {
    constructor.isAccessible = true
    val args = buildArguments(constructor.parameterTypes, executor, config, installer)
    if (args != null) {
        constructor.newInstance(*args)
    } else {
        null
    }
}.getOrNull()

private fun tryInvokeMethod(
    method: java.lang.reflect.Method,
    receiver: Any,
    executor: PromptExecutor? = null,
    config: Any? = null,
    installer: (GraphAIAgent.FeatureContext.() -> Unit)? = null,
): Any? = runCatching {
    method.isAccessible = true
    val args = buildArguments(method.parameterTypes, executor, config, installer)
    if (args != null) {
        method.invoke(receiver, *args)
    } else {
        null
    }
}.getOrNull()

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor?,
    config: Any?,
    installer: (GraphAIAgent.FeatureContext.() -> Unit)?,
): Array<Any?>? {
    val result = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        val value = when {
            executor != null && parameterType.isAssignableFrom(executor.javaClass) -> executor
            config != null && parameterType.isInstance(config) -> config
            executor != null && parameterType.name == "ai.koog.prompt.executor.model.PromptExecutor" -> executor
            config != null && parameterType.name == config.javaClass.name -> config
            isFunctionType(parameterType, arity = 1) ->
                installer
            parameterType == String::class.java -> "payment-status"
            parameterType == Int::class.javaPrimitiveType || parameterType == Integer::class.java -> 20
            parameterType == Boolean::class.javaPrimitiveType || parameterType == java.lang.Boolean::class.java -> false
            else -> null
        }
        if (value == null && parameterType.isPrimitive) {
            return null
        }
        result += value
    }
    return result.toTypedArray()
}

private fun createInstanceByTypes(target: Class<*>, candidates: List<Any?>): Any? {
    val constructors = buildList {
        addAll(target.declaredConstructors)
        addAll(target.constructors)
    }.filterNot { constructor ->
        constructor.parameterTypes.any { it.name.contains("DefaultConstructorMarker") || it.name.startsWith("kotlin.jvm.internal") }
    }.distinctBy { constructorSignature(it) }

    for (constructor in constructors) {
        val args = ArrayList<Any?>()
        for (parameterType in constructor.parameterTypes) {
            val match = candidates.firstOrNull { candidate ->
                candidate != null && parameterType.isAssignableFrom(candidate.javaClass)
            } ?: when {
                parameterType == String::class.java -> "payment-status"
                parameterType == Int::class.javaPrimitiveType || parameterType == Integer::class.java -> 20
                parameterType == Boolean::class.javaPrimitiveType || parameterType == java.lang.Boolean::class.java -> false
                else -> null
            }
            if (match == null && parameterType.isPrimitive) {
                args.clear()
                break
            }
            args += match
        }
        if (args.isNotEmpty() || constructor.parameterCount == 0) {
            val instance = runCatching {
                constructor.isAccessible = true
                constructor.newInstance(*args.toTypedArray())
            }.getOrNull()
            if (instance != null) {
                return instance
            }
        }
    }
    return null
}

private fun extractModel(executor: PromptExecutor): Any? {
    val methods = executor.javaClass.methods + executor.javaClass.declaredMethods
    for (method in methods) {
        if (method.parameterCount == 0 && method.name.contains("model", ignoreCase = true)) {
            val value = runCatching {
                method.isAccessible = true
                method.invoke(executor)
            }.getOrNull()
            if (value != null) {
                return value
            }
        }
    }

    val fields = executor.javaClass.fields + executor.javaClass.declaredFields
    for (field in fields) {
        if (field.name.contains("model", ignoreCase = true)) {
            val value = runCatching {
                field.isAccessible = true
                field.get(executor)
            }.getOrNull()
            if (value != null) {
                return value
            }
        }
    }

    return null
}

private fun isFunctionType(type: Class<*>, arity: Int): Boolean {
    if (!type.name.startsWith("kotlin.jvm.functions.Function")) {
        return false
    }
    val suffix = type.simpleName.removePrefix("Function")
    return suffix.toIntOrNull() == arity
}

private fun constructorSignature(constructor: Constructor<*>): String =
    constructor.parameterTypes.joinToString(prefix = "(", postfix = ")") { it.name }
