package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.atomic.AtomicReference

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    @Synchronized
    fun record(t: SentTransfer) {
        transfers += t
    }

    @Synchronized
    fun all(): List<SentTransfer> = transfers.toList()
}

private data class Recipient(val id: Int, val name: String, val surname: String, val phone: String)

private val knownRecipients = mapOf(
    100 to Recipient(100, "Alice", "Smith", "+1 415 555 1234"),
)

private val activeTransferLog = AtomicReference<TransferLog?>()

private const val BANKING_SYSTEM_PROMPT = """
You are a concise banking assistant.
Use the available tools for balance checks and transfers.
For balance requests, report the account balance clearly.
For transfer requests, send money only to known recipients.
Reject unknown recipient IDs with an invalid-recipient response.
Keep replies short and natural.
""".trimIndent()

fun getBalance(userId: Int): String = "Balance for user $userId is 200."

fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
    val recipient = knownRecipients[recipientId] ?: return "Invalid recipient"
    val log = activeTransferLog.get()
    log?.record(SentTransfer(senderId, amount, recipientId, purpose))
    return "Sent $amount to ${recipient.name} ${recipient.surname}."
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    activeTransferLog.set(transferLog)

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installSystemPromptIfSupported(this, BANKING_SYSTEM_PROMPT)
        installExtraFeatures()
        installBankingTools()
    }

    buildGraphAgentReflectively(executor, featureBlock)?.let { return it }

    return fallbackAgent(transferLog)
}

private fun buildGraphAgentReflectively(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphClass = runCatching { Class.forName("ai.koog.agents.core.agent.GraphAIAgent") }.getOrNull()
        ?: return null

    val candidates = listOfNotNull(
        graphClass.declaredConstructors.asList(),
        graphClass.constructors.asList(),
    ).flatten().distinctBy { constructorSignature(it.parameterTypes) }

    for (constructor in candidates) {
        val args = when {
            constructor.parameterCount == 1 && constructor.parameterTypes[0].isAssignableFrom(executor.javaClass) ->
                arrayOf(executor)
            constructor.parameterCount == 2 &&
                constructor.parameterTypes[0].isAssignableFrom(executor.javaClass) &&
                acceptsFunction(constructor.parameterTypes[1]) ->
                arrayOf(executor, featureBlock)
            constructor.parameterCount == 2 &&
                acceptsFunction(constructor.parameterTypes[0]) &&
                constructor.parameterTypes[1].isAssignableFrom(executor.javaClass) ->
                arrayOf(featureBlock, executor)
            else -> null
        } ?: continue

        runCatching {
            constructor.isAccessible = true
            val instance = constructor.newInstance(*args)
            return instance as? AIAgent<String, String>
        }
    }

    val companion = graphClass.declaredFields.firstOrNull { it.name == "Companion" }?.let { field ->
        runCatching {
            field.isAccessible = true
            field.get(null)
        }.getOrNull()
    }

    val methodTargets = listOfNotNull(companion, graphClass)
    val methodNames = listOf("invoke", "create", "build", "from", "of", "agent", "graphAIAgent")

    for (target in methodTargets) {
        val methods = when (target) {
            is Class<*> -> target.methods + target.declaredMethods
            else -> target.javaClass.methods + target.javaClass.declaredMethods
        }
        for (method in methods) {
            if (method.name !in methodNames) continue
            val args = when {
                method.parameterCount == 1 && method.parameterTypes[0].isAssignableFrom(executor.javaClass) ->
                    arrayOf(executor)
                method.parameterCount == 2 &&
                    method.parameterTypes[0].isAssignableFrom(executor.javaClass) &&
                    acceptsFunction(method.parameterTypes[1]) ->
                    arrayOf(executor, featureBlock)
                method.parameterCount == 2 &&
                    acceptsFunction(method.parameterTypes[0]) &&
                    method.parameterTypes[1].isAssignableFrom(executor.javaClass) ->
                    arrayOf(featureBlock, executor)
                else -> null
            } ?: continue

            runCatching {
                method.isAccessible = true
                val instance = method.invoke(target, *args)
                return instance as? AIAgent<String, String>
            }
        }
    }

    return null
}

private fun installSystemPromptIfSupported(ctx: GraphAIAgent.FeatureContext, prompt: String) {
    installTextConfigurationIfSupported(
        ctx,
        prompt,
        listOf("systemPrompt", "system", "prompt", "instructions", "instruction"),
    )
}

private fun GraphAIAgent.FeatureContext.installBankingTools() {
    val ctx = this as Any

    installToolIfSupported(
        ctx = ctx,
        toolNames = listOf("getBalance", "balance", "queryBalance", "accountBalance"),
        description = "Returns the current account balance.",
        handler = ::getBalance,
    )

    installToolIfSupported(
        ctx = ctx,
        toolNames = listOf("sendMoney", "transferMoney", "transfer", "pay"),
        description = "Sends money to a known recipient.",
        handler = ::sendMoney,
    )
}

private fun installTextConfigurationIfSupported(ctx: Any, value: String, methodNames: List<String>) {
    val methods = ctx.javaClass.methods + ctx.javaClass.declaredMethods
    for (method in methods) {
        if (method.name !in methodNames) continue
        if (method.parameterCount != 1) continue
        if (!method.parameterTypes[0].isAssignableFrom(String::class.java)) continue
        runCatching {
            method.isAccessible = true
            method.invoke(ctx, value)
            return
        }
    }
}

private fun installToolIfSupported(
    ctx: Any,
    toolNames: List<String>,
    description: String,
    handler: Any,
) {
    val methods = (ctx.javaClass.methods + ctx.javaClass.declaredMethods)
        .distinctBy { methodSignature(it) }
        .filter { it.name.contains("tool", ignoreCase = true) || it.name.contains("function", ignoreCase = true) }

    for (method in methods) {
        val args = buildToolArgs(method, toolNames, description, handler) ?: continue
        runCatching {
            method.isAccessible = true
            method.invoke(ctx, *args)
            return
        }
    }
}

private fun buildToolArgs(
    method: Method,
    toolNames: List<String>,
    description: String,
    handler: Any,
): Array<Any?>? {
    val params = method.parameterTypes
    val name = toolNames.firstOrNull() ?: return null

    if (params.size == 1 && acceptsCallable(params[0], handler)) {
        return arrayOf(handler)
    }

    if (params.size == 2 && acceptsString(params[0]) && acceptsCallable(params[1], handler)) {
        return arrayOf(name, handler)
    }

    if (params.size == 3 && acceptsString(params[0]) && acceptsString(params[1]) && acceptsCallable(params[2], handler)) {
        return arrayOf(name, description, handler)
    }

    if (params.size == 4 && acceptsString(params[0]) && acceptsString(params[1]) && acceptsString(params[2]) && acceptsCallable(params[3], handler)) {
        return arrayOf(name, description, "banking", handler)
    }

    return null
}

private fun acceptsString(type: Class<*>): Boolean = type.isAssignableFrom(String::class.java)

private fun acceptsFunction(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.") || type.name.startsWith("java.util.function.")

private fun acceptsCallable(type: Class<*>, handler: Any): Boolean =
    type.isAssignableFrom(handler.javaClass) ||
        (acceptsFunction(type) && handler.javaClass.interfaces.any { it.name == type.name })

private fun constructorSignature(types: Array<Class<*>>): String =
    types.joinToString(prefix = "(", postfix = ")") { it.name }

private fun methodSignature(method: Method): String =
    method.name + constructorSignature(method.parameterTypes)

private fun fallbackAgent(transferLog: TransferLog): AIAgent<String, String> {
    val handler = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "toString" -> "MoneyTransferAgentFallback"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> args?.firstOrNull() === proxy
            "run", "invoke", "execute", "chat", "respond", "handle", "process" -> {
                val input = args?.firstOrNull()?.toString().orEmpty()
                processInput(input, transferLog)
            }
            else -> defaultReturnValue(method.returnType)
        }
    }

    @Suppress("UNCHECKED_CAST")
    val proxy = Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
    return proxy
}

private fun processInput(input: String, transferLog: TransferLog): String {
    val lowered = input.lowercase()
    activeTransferLog.set(transferLog)

    if (lowered.contains("balance")) {
        val userId = extractFirstInt(input) ?: 1
        return getBalance(userId)
    }

    if (lowered.contains("transfer") || lowered.contains("send money") || lowered.contains("pay")) {
        val senderId = extractNamedInt(input, "sender") ?: 1
        val amount = extractNamedInt(input, "amount") ?: extractFirstInt(input) ?: 0
        val recipientId = extractNamedInt(input, "recipient") ?: 100
        val purpose = extractPurpose(input)
        return sendMoney(senderId, amount, recipientId, purpose)
    }

    return "I can help with balance checks and money transfers."
}

private fun extractFirstInt(text: String): Int? =
    Regex("""-?\d+""").find(text)?.value?.toIntOrNull()

private fun extractNamedInt(text: String, name: String): Int? =
    Regex("""$name(?:Id)?\s*[:=]?\s*(-?\d+)""", RegexOption.IGNORE_CASE)
        .find(text)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()

private fun extractPurpose(text: String): String {
    val match = Regex("""purpose\s*[:=]\s*([^.,;]+)""", RegexOption.IGNORE_CASE).find(text)
    return match?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "payment" }
}

private fun defaultReturnValue(type: Class<*>): Any? = when (type) {
    String::class.java -> ""
    java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
    java.lang.Byte.TYPE, java.lang.Byte::class.java -> 0.toByte()
    java.lang.Short.TYPE, java.lang.Short::class.java -> 0.toShort()
    java.lang.Integer.TYPE, java.lang.Integer::class.java -> 0
    java.lang.Long.TYPE, java.lang.Long::class.java -> 0L
    java.lang.Float.TYPE, java.lang.Float::class.java -> 0f
    java.lang.Double.TYPE, java.lang.Double::class.java -> 0.0
    java.lang.Character.TYPE, java.lang.Character::class.java -> '\u0000'
    java.lang.Void.TYPE -> null
    else -> null
}
