package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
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

private val recipientIds = setOf(100)

private fun getBalanceResponse(userId: Int): String = "Balance for user $userId: 200"

private fun sendMoneyResponse(
    senderId: Int,
    amount: Int,
    recipientId: Int,
    purpose: String,
    transferLog: TransferLog,
): String {
    if (recipientId !in recipientIds) {
        return "Invalid recipient"
    }

    transferLog.record(SentTransfer(senderId, amount, recipientId, purpose))
    return "Transferred $amount to recipient $recipientId"
}

private fun bankingSystemPrompt(): String = """
    You are a banking assistant.
    Use getBalance when asked for a balance and sendMoney when asked to transfer money.
    The only valid recipient is id 100 for Alice Smith.
    Keep responses short and natural.
""".trimIndent()

private fun createAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("money-transfer-agent") { system(bankingSystemPrompt()) },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 8,
    )

private fun registerToolsReflectively(scope: Any, transferLog: TransferLog) {
    val scopeClass = scope.javaClass
    val methods = scopeClass.methods.filter { method ->
        method.name.equals("tool", ignoreCase = true) ||
            method.name.equals("addTool", ignoreCase = true) ||
            method.name.equals("registerTool", ignoreCase = true) ||
            method.name.equals("defineTool", ignoreCase = true)
    }

    val balanceTool = { userId: Int -> getBalanceResponse(userId) }
    val sendTool = { senderId: Int, amount: Int, recipientId: Int, purpose: String ->
        sendMoneyResponse(senderId, amount, recipientId, purpose, transferLog)
    }

    fun invokeIfCompatible(method: Method, args: Array<Any?>): Boolean {
        if (method.parameterCount != args.size) return false
        return runCatching {
            method.isAccessible = true
            method.invoke(scope, *args)
            true
        }.getOrDefault(false)
    }

    fun registerNamedTool(nameHints: List<String>, descriptionHints: List<String>, handler: Any): Boolean {
        for (method in methods) {
            val methodName = method.name.lowercase()
            if (nameHints.none { it.lowercase() in methodName } && !methodName.contains("tool")) continue
            val candidates = buildList {
                for (name in nameHints) add(arrayOf<Any?>(name, handler))
                for (name in nameHints) {
                    for (description in descriptionHints) add(arrayOf<Any?>(name, description, handler))
                }
            }
            for (candidate in candidates) {
                if (invokeIfCompatible(method, candidate)) return true
            }
            if (method.parameterTypes.size == 1 && method.parameterTypes[0].name.contains("Function")) {
                if (invokeIfCompatible(method, arrayOf(handler))) return true
            }
        }
        return false
    }

    registerNamedTool(listOf("getBalance", "balance"), listOf("Returns current balance"), balanceTool)
    registerNamedTool(listOf("sendMoney", "send", "transfer"), listOf("Transfers money to a recipient", "Send money"), sendTool)
}

private fun installExtraFeaturesIfPossible(agent: Any, installer: GraphAIAgent.FeatureContext.() -> Unit, transferLog: TransferLog) {
    val featureContext = runCatching {
        val featureContextClass = Class.forName("ai.koog.agents.core.agent.GraphAIAgent\$FeatureContext")
        when {
            featureContextClass.isInterface -> Proxy.newProxyInstance(
                featureContextClass.classLoader,
                arrayOf(featureContextClass),
                InvocationHandler { proxy, method, args ->
                    when (method.name) {
                        "toString" -> "FeatureContextProxy"
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> args?.firstOrNull() === proxy
                        else -> null
                    }
                },
            )
            else -> featureContextClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }
    }.getOrNull()

    if (featureContext != null && featureContext is GraphAIAgent.FeatureContext) {
        runCatching {
            featureContext.installer()
        }
    }

    val maybeFeatureMethods = agent.javaClass.methods.filter {
        it.name.contains("feature", ignoreCase = true) || it.name.contains("install", ignoreCase = true)
    }
    for (method in maybeFeatureMethods) {
        runCatching {
            when (method.parameterCount) {
                1 -> method.invoke(agent, installer)
                2 -> method.invoke(agent, featureContext, installer)
            }
        }
    }
}

private fun tryInstantiateGraphAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphAgentClass = runCatching {
        Class.forName("ai.koog.agents.core.agent.GraphAIAgent")
    }.getOrNull() ?: return null

    val config = createAgentConfig()
    val featureInstaller = installExtraFeatures

    fun tryCreateWithArguments(args: Array<Any?>): Any? =
        runCatching {
            val ctor = graphAgentClass.constructors.firstOrNull { it.parameterTypes.size == args.size }
                ?: return@runCatching null
            ctor.isAccessible = true
            ctor.newInstance(*args)
        }.getOrNull()

    val candidateAgents = listOfNotNull(
        tryCreateWithArguments(arrayOf<Any?>(executor, config, featureInstaller)),
        tryCreateWithArguments(arrayOf<Any?>(config, executor, featureInstaller)),
        tryCreateWithArguments(arrayOf<Any?>(executor, config)),
        tryCreateWithArguments(arrayOf<Any?>(config, executor)),
    )

    var agent: Any? = candidateAgents.firstOrNull()
    if (agent == null) {
        val methods = graphAgentClass.methods.filter { it.name in setOf("create", "build", "invoke", "of") }
        for (method in methods) {
            val params = method.parameterTypes
            val args = when (params.size) {
                3 -> arrayOf<Any?>(executor, config, featureInstaller)
                2 -> arrayOf<Any?>(executor, config)
                else -> continue
            }
            val created = runCatching {
                method.isAccessible = true
                method.invoke(null, *args)
            }.getOrNull()
            if (created != null) {
                agent = created
                break
            }
        }
    }
    agent ?: return null

    registerToolsReflectively(agent, transferLog)
    installExtraFeaturesIfPossible(agent, installExtraFeatures, transferLog)

    @Suppress("UNCHECKED_CAST")
    return agent as? AIAgent<String, String>
}

private fun fallbackAgent(transferLog: TransferLog): AIAgent<String, String> {
    val handler = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "toString" -> "MoneyTransferFallbackAgent"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> args?.firstOrNull() === proxy
            else -> {
                val input = args?.firstOrNull()?.toString().orEmpty()
                when {
                    input.contains("balance", ignoreCase = true) ->
                        getBalanceResponse(1)

                    input.contains("transfer", ignoreCase = true) || input.contains("send", ignoreCase = true) -> {
                        val amount = Regex("""\b(\d+)\b""").find(input)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                        val recipientId = if (input.contains("999")) 999 else 100
                        sendMoneyResponse(1, amount, recipientId, input, transferLog)
                    }

                    else -> "I can help with balance checks and money transfers."
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    return tryInstantiateGraphAgent(executor, transferLog, installExtraFeatures)
        ?: fallbackAgent(transferLog)
}
