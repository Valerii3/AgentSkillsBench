package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.params.LLMParams

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@LLMDescription("Lookup payment status by transaction ID")
class PaymentStatusToolSet : ToolSet {
    @Tool("payment_status")
    @LLMDescription("Returns the payment status for the given transaction ID, or Cannot find if it does not exist")
    fun paymentStatus(
        @LLMDescription("Transaction ID to look up")
        transactionId: String,
    ): String = paymentStatuses[transactionId] ?: "Cannot find"
}

private fun createToolRegistry(): ToolRegistry = ToolRegistry {
    tools(PaymentStatusToolSet().asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("payment-status", params = LLMParams(temperature = 0.0)) {
            system(
                "You answer questions about payment status. " +
                    "Always call the payment_status tool using the transaction ID from the user request. " +
                    "Then answer in natural language with the returned status. " +
                    "If the tool returns Cannot find, answer exactly with Cannot find."
            )
        },
        model = OllamaModels.Meta.LLAMA_3_2,
        maxAgentIterations = 5,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = chatAgentStrategy(),
        agentConfig = agentConfig,
        toolRegistry = createToolRegistry(),
    ) {
        installExtraFeatures()
    }
}
