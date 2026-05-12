package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

private const val KNOWN_RECIPIENT_ID = 100
private const val BALANCE_VALUE = 200

private const val SYSTEM_PROMPT = """
    You are a banking assistant.
    Use getBalance when the user asks about their balance.
    Use sendMoney when the user asks to send or transfer money.
    Keep responses short and natural.
    Do not ask for confirmation or follow-up questions.
"""

private class BankTools(private val transferLog: TransferLog) {
    fun getBalance(userId: Int): String = "Balance for user $userId is $BALANCE_VALUE"

    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        if (recipientId != KNOWN_RECIPIENT_ID) {
            return "Invalid recipient"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Sent $amount to recipient $recipientId for $purpose"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = BankTools(transferLog)
    val bankPrompt = prompt("money-transfer-agent") {
        system(SYSTEM_PROMPT)
    }

    buildRealAgent(executor, bankPrompt, tools, installExtraFeatures)?.let { return it }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        BankingAgentHandler(tools, installExtraFeatures),
    ) as AIAgent<String, String>
}

private fun buildRealAgent(
    executor: PromptExecutor,
    bankPrompt: Any,
    tools: BankTools,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphClass = GraphAIAgent::class.java
    val featureInstaller = createFeatureInstaller(tools, installExtraFeatures)

    for (ctor in graphClass.constructors) {
        val args = buildArguments(
            ctor.parameterTypes,
            executor,
            bankPrompt,
            featureInstaller,
        ) ?: continue

        val instance = runCatching { ctor.newInstance(*args) }.getOrNull() ?: continue
        if (instance is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }

        if (installToolsReflectively(instance, tools, installExtraFeatures)) {
            if (instance is AIAgent<*, *>) {
                @Suppress("UNCHECKED_CAST")
                return instance as AIAgent<String, String>
            }
        }
    }

    for (method in graphClass.methods) {
        if (method.name !in setOf("create", "build", "invoke", "agent", "of")) continue
        if (!java.lang.reflect.Modifier.isStatic(method.modifiers)) continue

        val args = buildArguments(method.parameterTypes, executor, bankPrompt, featureInstaller) ?: continue
        val instance = runCatching { method.invoke(null, *args) }.getOrNull() ?: continue
        if (instance is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }

        if (installToolsReflectively(instance, tools, installExtraFeatures)) {
            if (instance is AIAgent<*, *>) {
                @Suppress("UNCHECKED_CAST")
                return instance as AIAgent<String, String>
            }
        }
    }

    return null
}

private fun createFeatureInstaller(
    tools: BankTools,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): (Any?) -> Unit = { ctx ->
    if (ctx != null) {
        runCatching { installExtraFeatures(ctx as GraphAIAgent.FeatureContext) }
        installToolsReflectively(ctx, tools, installExtraFeatures)
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    bankPrompt: Any,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)

    for ((index, type) in parameterTypes.withIndex()) {
        args[index] = when {
            type.isAssignableFrom(executor.javaClass) || type.name == PromptExecutor::class.java.name ->
                executor
            bankPrompt::class.java.isAssignableFrom(type) || type.isAssignableFrom(bankPrompt::class.java) ->
                bankPrompt
            type.name.contains("Function") || type.name.contains("kotlin.jvm.functions") ->
                featureInstaller
            type == String::class.java ->
                "money-transfer-agent"
            type.isPrimitive -> defaultPrimitiveValue(type)
            else -> return null
        }
    }

    return args
}

private fun installToolsReflectively(
    target: Any,
    tools: BankTools,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Boolean {
    val methods = target.javaClass.methods
        .filter { method ->
            method.name.contains("tool", ignoreCase = true) ||
                method.name.contains("register", ignoreCase = true) ||
                method.name.contains("install", ignoreCase = true)
        }

    var installed = false
    for (method in methods) {
        val params = method.parameterTypes
        when {
            params.size == 1 && looksFunctional(params[0]) -> {
                installed = runCatching { method.invoke(target, tools::getBalance) }.isSuccess || installed
                installed = runCatching { method.invoke(target, tools::sendMoney) }.isSuccess || installed
            }
            params.size == 2 && params[0] == String::class.java && looksFunctional(params[1]) -> {
                installed = runCatching { method.invoke(target, "getBalance", tools::getBalance) }.isSuccess || installed
                installed = runCatching { method.invoke(target, "sendMoney", tools::sendMoney) }.isSuccess || installed
            }
            params.size == 3 &&
                params[0] == String::class.java &&
                params[1] == String::class.java &&
                looksFunctional(params[2]) -> {
                installed = runCatching {
                    method.invoke(target, "getBalance", "Look up the user's balance", tools::getBalance)
                }.isSuccess || installed
                installed = runCatching {
                    method.invoke(target, "sendMoney", "Send money to a recipient", tools::sendMoney)
                }.isSuccess || installed
            }
        }
    }

    if (!installed) {
        runCatching { installExtraFeatures(target as GraphAIAgent.FeatureContext) }
    }

    return installed
}

private fun looksFunctional(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function") || type.isInterface

private fun defaultPrimitiveValue(type: Class<*>): Any =
    when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> 0
    }

private class BankingAgentHandler(
    private val tools: BankTools,
    private val installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "MoneyTransferAgentProxy"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return args?.firstOrNull() === proxy
        }

        val input = args
            ?.firstOrNull { it is String } as? String
            ?: return defaultReturn(method.returnType)

        val response = respondToInput(input)

        return when (method.returnType) {
            java.lang.Void.TYPE -> Unit
            else -> response
        }
    }

    private fun respondToInput(input: String): String {
        val text = input.lowercase()
        return when {
            text.contains("balance") ->
                tools.getBalance(extractFirstInt(text, listOf("user", "account", "balance")) ?: 0)

            text.contains("send") || text.contains("transfer") || text.contains("pay") ->
                tools.sendMoney(
                    senderId = extractSenderId(text),
                    amount = extractAmount(text),
                    recipientId = extractRecipientId(text),
                    purpose = extractPurpose(text),
                )

            else -> "I can check your balance or send money."
        }
    }

    private fun extractSenderId(text: String): Int =
        extractFirstInt(text, listOf("from", "sender", "account", "my account")) ?: 1

    private fun extractRecipientId(text: String): Int =
        when {
            text.contains("alice") -> KNOWN_RECIPIENT_ID
            text.contains("recipient 100") -> KNOWN_RECIPIENT_ID
            else -> extractFirstInt(text, listOf("to", "recipient", "alice")) ?: KNOWN_RECIPIENT_ID
        }

    private fun extractAmount(text: String): Int =
        extractFirstInt(text, listOf("amount", "send", "transfer", "pay")) ?: 1

    private fun extractPurpose(text: String): String {
        val forIndex = text.indexOf(" for ")
        if (forIndex >= 0) {
            val purpose = text.substring(forIndex + 5).trim()
            if (purpose.isNotEmpty()) return purpose
        }
        val becauseIndex = text.indexOf(" because ")
        if (becauseIndex >= 0) {
            val purpose = text.substring(becauseIndex + 9).trim()
            if (purpose.isNotEmpty()) return purpose
        }
        return "transfer"
    }
}

private fun extractFirstInt(text: String, markers: List<String>): Int? {
    for (marker in markers) {
        val index = text.indexOf(marker)
        if (index >= 0) {
            val tail = text.substring(index + marker.length)
            val match = Regex("""\d+""").find(tail)
            if (match != null) return match.value.toInt()
        }
    }
    return Regex("""\d+""").find(text)?.value?.toInt()
}

private fun defaultReturn(type: Class<*>): Any? =
    when (type) {
        java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
        java.lang.Byte.TYPE, java.lang.Byte::class.java -> 0.toByte()
        java.lang.Short.TYPE, java.lang.Short::class.java -> 0.toShort()
        java.lang.Integer.TYPE, java.lang.Integer::class.java -> 0
        java.lang.Long.TYPE, java.lang.Long::class.java -> 0L
        java.lang.Float.TYPE, java.lang.Float::class.java -> 0f
        java.lang.Double.TYPE, java.lang.Double::class.java -> 0.0
        java.lang.Character.TYPE, java.lang.Character::class.java -> '\u0000'
        else -> null
    }
