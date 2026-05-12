package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.jvm.functions.Function1
import kotlin.reflect.KFunction

private val PAYMENT_STATUSES = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private fun payment_status(transactionId: String): String {
    val status = PAYMENT_STATUSES[transactionId]
    return status ?: "Cannot find transaction $transactionId"
}

@Suppress("UNCHECKED_CAST")
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("payment-status-agent") {
            system(
                """
                You answer payment status questions.
                Extract the transaction ID from the user's request.
                Always call the payment_status tool with the transactionId argument.
                Reply in natural language and include the returned status.
                If the tool says it cannot find the transaction, tell the user that you cannot find it.
                """.trimIndent(),
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installConfigIfSupported(this, config)
        registerPaymentTool(this, ::payment_status)
        installExtraFeatures()
    }

    return instantiateGraphAgent(executor, config, featureBlock)
}

private fun instantiateGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val lambda = featureBlock as Function1<Any?, Unit>
    val graphAgentClass = GraphAIAgent::class.java

    buildCandidates(executor, config, lambda).forEach { values ->
        graphAgentClass.declaredConstructors.forEach { constructor ->
            constructor.trySetAccessible()
            buildInvocationArgs(constructor.parameterTypes.toList(), values)?.let { args ->
                val instance = constructor.newInstance(*args)
                if (instance is AIAgent<*, *>) {
                    return instance as AIAgent<String, String>
                }
            }
        }
    }

    val companion = runCatching {
        graphAgentClass.getDeclaredField("Companion").apply { trySetAccessible() }.get(null)
    }.getOrNull()

    val factories = graphAgentClass.methods.toList() + (companion?.javaClass?.methods?.toList().orEmpty())
    buildCandidates(executor, config, lambda).forEach { values ->
        factories
            .filter { method ->
                AIAgent::class.java.isAssignableFrom(method.returnType) ||
                    GraphAIAgent::class.java.isAssignableFrom(method.returnType)
            }
            .forEach { method ->
                buildInvocationArgs(method.parameterTypes.toList(), values)?.let { args ->
                    val target = if (method.declaringClass == graphAgentClass) null else companion
                    val instance = method.invoke(target, *args)
                    if (instance is AIAgent<*, *>) {
                        return instance as AIAgent<String, String>
                    }
                }
            }
    }

    error("Unable to construct GraphAIAgent with the available Koog API surface")
}

private fun buildCandidates(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Function1<Any?, Unit>,
): List<List<Any>> = listOf(
    listOf(executor, config, featureBlock),
    listOf(executor, featureBlock),
    listOf(config, featureBlock),
    listOf(executor, config),
    listOf(executor),
)

private fun buildInvocationArgs(
    parameterTypes: List<Class<*>>,
    values: List<Any>,
): Array<Any?>? {
    val remaining = values.toMutableList()
    val args = arrayOfNulls<Any>(parameterTypes.size)

    parameterTypes.forEachIndexed { index, parameterType ->
        val matchIndex = remaining.indexOfFirst { value -> parameterType.accepts(value) }
        if (matchIndex == -1) {
            return null
        }
        args[index] = remaining.removeAt(matchIndex)
    }

    return args
}

private fun Class<*>.accepts(value: Any): Boolean {
    if (isAssignableFrom(value.javaClass)) {
        return true
    }

    if (name == Function1::class.java.name && value is Function1<*, *>) {
        return true
    }

    return false
}

private fun installConfigIfSupported(target: Any, config: AIAgentConfig) {
    val methodNames = listOf("agentConfig", "config", "setAgentConfig", "setConfig")
    methodNames.forEach { methodName ->
        target.javaClass.methods
            .filter { it.name == methodName && it.parameterCount == 1 }
            .firstOrNull { it.parameterTypes[0].accepts(config) }
            ?.let { method ->
                runCatching { method.invoke(target, config) }
                return
            }
    }
}

private fun registerPaymentTool(target: Any, toolFunction: KFunction<String>) {
    val methodNames = listOf("tool", "tools", "registerTool", "registerTools")

    methodNames.forEach { methodName ->
        target.javaClass.methods
            .filter { it.name == methodName }
            .forEach { method ->
                buildToolRegistrationArgs(method.parameterTypes.toList(), toolFunction)?.let { args ->
                    val success = runCatching {
                        method.invoke(target, *args)
                        true
                    }.getOrDefault(false)
                    if (success) {
                        return
                    }
                }
            }
    }

    error("Unable to register payment_status tool on GraphAIAgent feature context")
}

private fun buildToolRegistrationArgs(
    parameterTypes: List<Class<*>>,
    toolFunction: KFunction<String>,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) {
        return null
    }

    if (parameterTypes.size == 1) {
        val type = parameterTypes.single()
        return when {
            type.accepts(toolFunction) -> arrayOf(toolFunction)
            type.isArray -> {
                val componentType = type.componentType ?: return null
                if (!componentType.accepts(toolFunction)) {
                    return null
                }
                val array = java.lang.reflect.Array.newInstance(componentType, 1)
                java.lang.reflect.Array.set(array, 0, toolFunction)
                arrayOf(array)
            }
            else -> null
        }
    }

    if (parameterTypes.size == 2 &&
        parameterTypes[0].accepts("payment_status") &&
        parameterTypes[1].accepts(toolFunction)
    ) {
        return arrayOf("payment_status", toolFunction)
    }

    if (parameterTypes.size == 3 &&
        parameterTypes[0].accepts("payment_status") &&
        parameterTypes[1].accepts("Lookup a payment status by transaction ID.") &&
        parameterTypes[2].accepts(toolFunction)
    ) {
        return arrayOf("payment_status", "Lookup a payment status by transaction ID.", toolFunction)
    }

    return null
}

private fun Class<*>.accepts(value: String): Boolean =
    this == String::class.java || this == CharSequence::class.java || isAssignableFrom(String::class.java)
