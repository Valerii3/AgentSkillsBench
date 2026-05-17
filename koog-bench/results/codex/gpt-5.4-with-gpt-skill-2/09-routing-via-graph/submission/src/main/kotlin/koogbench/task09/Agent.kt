package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("A banking request classified by intent and preserving the original user request text.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the user wants to transfer money or analyze transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request text that should be routed to the selected branch.")
    val userRequest: String,
)

@LLMDescription("Tools limited to transfer operations.")
private class TransferToolSet : ToolSet {
    @Tool
    @LLMDescription("Records a mock money transfer request for the transfer branch.")
    fun recordTransfer(
        @LLMDescription("The transfer request text.")
        request: String,
    ): String = "Transfer tool received: $request"
}

@LLMDescription("Tools limited to analytics operations.")
private class AnalyticsToolSet : ToolSet {
    @Tool
    @LLMDescription("Records a mock transaction analysis request for the analytics branch.")
    fun analyzeTransactions(
        @LLMDescription("The analytics request text.")
        request: String,
    ): String = "Analytics tool received: $request"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferTools = TransferToolSet().asTools()
    val analyticsTools = AnalyticsToolSet().asTools()

    val toolRegistry = ToolRegistry {
        tools(transferTools)
        tools(analyticsTools)
    }

    val bankingRouterStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classifyRequest") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>("classifyStructuredRequest")
            val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                "unwrapClassification"
            ) { result ->
                result.getOrThrow().data
            }

            edge(nodeStart forwardTo classify)
            edge(classify forwardTo unwrapClassification)
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferMoney by subgraph<ClassifiedBankRequest, String>(
            name = "transferMoney",
            tools = transferTools,
        ) {
            val finalizeTransfer by node("finalizeTransfer") { request: ClassifiedBankRequest ->
                "Transfer branch completed for: ${request.userRequest}"
            }

            edge(nodeStart forwardTo finalizeTransfer)
            edge(finalizeTransfer forwardTo nodeFinish)
        }

        val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
            name = "transactionAnalysis",
            tools = analyticsTools,
        ) {
            val finalizeAnalytics by node("finalizeAnalytics") { request: ClassifiedBankRequest ->
                "Analytics branch completed for: ${request.userRequest}"
            }

            edge(nodeStart forwardTo finalizeAnalytics)
            edge(finalizeAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferMoney onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo transactionAnalysis onCondition { it.requestType == RequestType.Analytics })
        edge(transferMoney forwardTo nodeFinish)
        edge(transactionAnalysis forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("banking-router") {
            system(
                """
                You are a banking request router.
                Classify each user request as either Transfer or Analytics.
                Keep the original request text in userRequest.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = bankingRouterStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
