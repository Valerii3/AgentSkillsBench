package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.llms.SingleLLMPromptExecutor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel

// Payment data
private val paymentData = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending"
)

@LLMDescription("Tools for payment status lookup")
class PaymentTools : ToolSet {
    @Tool
    @LLMDescription("Look up the payment status for a transaction")
    fun payment_status(
        @LLMDescription("The transaction ID to look up") transactionId: String
    ): String {
        return paymentData[transactionId]?.let { status ->
            "Status: $status"
        } ?: "Cannot find"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: ai.koog.agents.core.agent.GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentTools())
    }

    // Extract model from executor - should be SingleLLMPromptExecutor
    val model: LLModel = (executor as? SingleLLMPromptExecutor)?.model
        ?: throw IllegalArgumentException("PromptExecutor must be a SingleLLMPromptExecutor with a model property")

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You are a helpful assistant that answers questions about payment statuses. " +
                      "When asked about a transaction, use the payment_status tool to look up its status " +
                      "and provide a natural language response.",
        maxIterations = 20,
        installFeatures = installExtraFeatures
    )
}
