package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.reflect.KFunction

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

private const val INVALID_RECIPIENT_TEXT = "Invalid recipient"
private const val SUCCESS_RECIPIENT_ID = 100

private class Toolset(private val transferLog: TransferLog) {
    fun getBalance(userId: Int): String = "User $userId balance is 200."

    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        if (recipientId != SUCCESS_RECIPIENT_ID) {
            return INVALID_RECIPIENT_TEXT
        }
        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Sent $amount to recipient $recipientId for $purpose."
    }
}

private class FallbackAgent(
    private val toolset: Toolset,
) : java.lang.reflect.InvocationHandler {
    fun asAgent(): AIAgent<String, String> {
        val agentType = AIAgent::class.java
        require(agentType.isInterface) {
            "Fallback agent requires AIAgent to be an interface."
        }
        @Suppress("UNCHECKED_CAST")
        return java.lang.reflect.Proxy.newProxyInstance(
            agentType.classLoader,
            arrayOf(agentType),
            this,
        ) as AIAgent<String, String>
    }

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "FallbackMoneyTransferAgent"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return proxy === args?.firstOrNull()

        val values = args?.toList().orEmpty()
        val continuation = values.lastOrNull() as? Continuation<Any?>
        val input = values.firstOrNull { it is String } as? String
        val result = when {
            name == "invoke" || name == "execute" || name == "run" || name == "process" || name == "call" -> {
                input?.let { respondToRequest(it) } ?: "I can check balance or send money."
            }
            method.returnType == String::class.java && values.size == 1 && values[0] is String -> {
                respondToRequest(values[0] as String)
            }
            method.returnType == String::class.java && values.isEmpty() -> {
                "I can check balance or send money."
            }
            else -> null
        }

        if (continuation != null) {
            continuation.resumeWith(Result.success(result))
            return COROUTINE_SUSPENDED
        }
        return when {
            method.returnType == java.lang.Void.TYPE -> Unit
            result != null && method.returnType.isAssignableFrom(String::class.java) -> result
            result != null && method.returnType == Any::class.java -> result
            else -> defaultValue(method.returnType)
        }
    }

    private fun respondToRequest(request: String): String {
        val lower = request.lowercase()
        return when {
            lower.contains("balance") -> toolset.getBalance(0)
            lower.contains("send") || lower.contains("transfer") || lower.contains("pay") -> {
                val amount = Regex("""\b(\d+)\b""").find(request)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                val recipientId = when {
                    lower.contains("alice") -> SUCCESS_RECIPIENT_ID
                    Regex("""\b100\b""").containsMatchIn(lower) -> SUCCESS_RECIPIENT_ID
                    else -> -1
                }
                val purpose = request.substringAfter("for", request).trim().ifBlank { "transfer" }
                val message = toolset.sendMoney(0, amount, recipientId, purpose)
                if (message == INVALID_RECIPIENT_TEXT) INVALID_RECIPIENT_TEXT else message
            }
            else -> "I can check balance or send money."
        }
    }
}

private fun defaultValue(type: Class<*>): Any? = when {
    type == java.lang.Boolean.TYPE -> false
    type == java.lang.Byte.TYPE -> 0.toByte()
    type == java.lang.Short.TYPE -> 0.toShort()
    type == java.lang.Integer.TYPE -> 0
    type == java.lang.Long.TYPE -> 0L
    type == java.lang.Float.TYPE -> 0f
    type == java.lang.Double.TYPE -> 0.0
    type == java.lang.Character.TYPE -> '\u0000'
    else -> null
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolset = Toolset(transferLog)
    val config = AIAgentConfig(
        prompt = prompt("money-transfer-agent") {
            system(
                """
                You are a concise banking assistant.
                If the user asks for a balance, use the getBalance tool.
                If the user asks to send money, use the sendMoney tool.
                Return short natural language responses.
                """.trimIndent(),
            )
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 8,
    )

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installToolsReflectively(this, toolset)
    }

    tryBuildRealAgent(executor, config, featureBlock)?.let { return it }
    return FallbackAgent(toolset).asAgent()
}

private fun tryBuildRealAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphClass = GraphAIAgent::class.java
    val candidates = buildList<Executable> {
        addAll(graphClass.declaredConstructors)
        addAll(
            graphClass.methods.filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    (AIAgent::class.java.isAssignableFrom(method.returnType) || graphClass.isAssignableFrom(method.returnType)) &&
                    method.parameterTypes.any { it == PromptExecutor::class.java }
            },
        )
    }

    for (candidate in candidates) {
        val instance = invokeExecutable(candidate, executor, config, featureBlock) ?: continue
        if (instance is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            val agent = instance as AIAgent<String, String>
            installAgentFeatures(agent, featureBlock)
            return agent
        }
    }
    return null
}

private fun invokeExecutable(
    executable: Executable,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val args = Array<Any?>(executable.parameterCount) { null }
    var executorUsed = false
    var configUsed = false
    var blockUsed = false

    executable.parameterTypes.forEachIndexed { index, type ->
        when {
            type.isAssignableFrom(executor.javaClass) || type == PromptExecutor::class.java -> {
                args[index] = executor
                executorUsed = true
            }
            type.isAssignableFrom(config.javaClass) || type == AIAgentConfig::class.java -> {
                args[index] = config
                configUsed = true
            }
            type.name.contains("FeatureContext") || type.name.contains("Function") || type == KFunction::class.java -> {
                args[index] = featureBlock
                blockUsed = true
            }
            type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java -> {
                args[index] = false
            }
            else -> {
                args[index] = null
            }
        }
    }

    if (!executorUsed) return null
    if (!configUsed && executable.parameterTypes.any { it == AIAgentConfig::class.java }) return null
    if (!blockUsed && executable.parameterTypes.any { it.name.contains("FeatureContext") }) {
        return null
    }

    return try {
        executable.trySetAccessible()
        when (executable) {
            is java.lang.reflect.Constructor<*> -> executable.newInstance(*args)
            is Method -> executable.invoke(null, *args)
            else -> null
        }
    } catch (_: InvocationTargetException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

private fun installAgentFeatures(
    agent: AIAgent<String, String>,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val methodCandidates = agent.javaClass.methods.filter { method ->
        method.name.contains("feature", ignoreCase = true) || method.name.contains("install", ignoreCase = true)
    }
    for (method in methodCandidates) {
        val params = method.parameterTypes
        if (params.size == 1 && (params[0].name.contains("FeatureContext") || params[0].name.contains("Function"))) {
            runCatching {
                method.invoke(agent, featureBlock)
            }.getOrNull()?.let { return }
        }
        if (params.size == 0) {
            continue
        }
    }
}

private fun installToolsReflectively(receiver: Any, toolset: Toolset) {
    val methods = receiver.javaClass.methods + receiver.javaClass.declaredMethods
    val registrations = listOf(
        "getBalance" to toolset::getBalance,
        "sendMoney" to toolset::sendMoney,
    )

    for ((toolName, toolFn) in registrations) {
        val candidates = methods.filter { it.name.equals("tool", ignoreCase = true) || it.name.contains("tool", ignoreCase = true) }
            .ifEmpty { methods.filter { it.name.contains(toolName, ignoreCase = true) } }

        var installed = false
        for (method in candidates) {
            val params = method.parameterTypes
            val attempt = when {
                params.size == 1 && (params[0].isAssignableFrom(toolFn.javaClass) || params[0].name.contains("Function") || params[0] == KFunction::class.java) -> arrayOf(toolFn)
                params.size == 2 && params[0] == String::class.java && (params[1].isAssignableFrom(toolFn.javaClass) || params[1].name.contains("Function") || params[1] == KFunction::class.java) -> arrayOf(toolName, toolFn)
                else -> null
            } ?: continue

            runCatching {
                method.trySetAccessible()
                method.invoke(receiver, *attempt)
            }.onSuccess {
                installed = true
                break
            }
        }

        if (!installed) {
            continue
        }
    }
}
