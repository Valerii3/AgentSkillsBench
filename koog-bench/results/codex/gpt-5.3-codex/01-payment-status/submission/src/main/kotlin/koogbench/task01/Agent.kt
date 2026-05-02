package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.AIAgentEdgeBuilderIntermediate
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.utils.None
import ai.koog.agents.core.utils.Some
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlinx.serialization.Serializable

@Serializable
data class Args(val transactionId: String)

private object PaymentStatusTool :
    SimpleTool<Args>(
        Args.serializer(),
        name = "payment_status",
        description = "Looks up current payment status by transaction ID",
    ) {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    override suspend fun execute(args: Args): String {
        val status = statuses[args.transactionId]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment with transactionId=${args.transactionId}"
        }
    }
}

private val paymentStatusStrategy = strategy<String, String>("payment-status") {
    val request by nodeLLMRequest("request")
    val execute by nodeExecuteTool("execute_tool")
    val send by nodeLLMSendToolResult("send_tool_result")

    then(nodeStart, request)

    edge(
        AIAgentEdgeBuilderIntermediate(request, execute) { _, output, _ ->
            when (output) {
                is Message.Tool.Call -> Some(output)
                else -> None
            }
        },
    )

    then(execute, send)

    edge(
        AIAgentEdgeBuilderIntermediate(send, nodeFinish) { _, output, _ ->
            Some(output.content)
        },
    )
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry().apply {
        add(PaymentStatusTool)
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(
            "You are a payment status assistant. Always call the payment_status tool using the exact transactionId " +
                "from the user's request, then reply with the tool result.",
        )
        .toolRegistry(toolRegistry)
        .graphStrategy(paymentStatusStrategy)
        .install(installExtraFeatures)
        .build()
}
