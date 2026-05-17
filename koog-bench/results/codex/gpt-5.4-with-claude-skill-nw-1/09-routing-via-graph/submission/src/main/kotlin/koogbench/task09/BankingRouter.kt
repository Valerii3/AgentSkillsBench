package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.onCondition
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("task09-banking-router") {
            system(
                """
                You are a banking request classifier.
                Classify each user request into exactly one of these enum values:
                - Transfer: requests about sending, moving, wiring, paying, or transferring money.
                - Analytics: requests about analyzing, summarizing, categorizing, reviewing, or explaining transactions or spending.

                Return structured data matching ClassifiedBankRequest.
                Preserve the user's original request text in userRequest.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    val strategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classify-request") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classify-structured",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send \$250 to Alex for rent.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Analyze my grocery transactions from last month.",
                    ),
                ),
            )
            val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                "unwrap-classification"
            ) { result ->
                result.getOrElse { error ->
                    throw IllegalStateException("Structured classification failed", error)
                }.structure
            }

            edge(nodeStart forwardTo classify)
            edge(classify forwardTo unwrapClassification)
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val respondTransfer by node<ClassifiedBankRequest, String>("respond-transfer") { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respondTransfer)
            edge(respondTransfer forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val respondAnalytics by node<ClassifiedBankRequest, String>("respond-analytics") { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respondAnalytics)
            edge(respondAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            (classifyRequest forwardTo transferBranch)
                onCondition { classified -> classified.requestType == RequestType.Transfer }
        )
        edge(
            (classifyRequest forwardTo analyticsBranch)
                onCondition { classified -> classified.requestType == RequestType.Analytics }
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        toolRegistry = ToolRegistry.EMPTY,
        strategy = strategy,
        agentConfig = agentConfig,
        installFeatures = installExtraFeatures,
    )
}
