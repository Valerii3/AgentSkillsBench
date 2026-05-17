package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("A banking request classified into a single routing category.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the request is about transferring money or analyzing transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original user banking request.")
    val userRequest: String,
)

private const val SYSTEM_PROMPT = """
You are a banking request router.
Classify each request into exactly one category:
- Transfer: moving money, sending money, wiring funds, paying someone, or transferring between accounts.
- Analytics: reviewing, analyzing, summarizing, categorizing, or explaining transaction history, spending, balances, or account activity.

Always preserve the user's request text in the structured output.
Choose the single best category and do not invent extra fields.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routerStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classify-request") {
            val classifyStructured by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classify-structured",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 50 dollars to Alex tomorrow.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Analyze my restaurant spending for last month.",
                    ),
                ),
            )
            val extractClassification by node<Result<ai.koog.prompt.structure.StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                "extract-classification",
            ) { result ->
                result.getOrElse { error("Failed to classify bank request: ${it.message}") }.data
            }

            edge(nodeStart forwardTo classifyStructured)
            edge(classifyStructured forwardTo extractClassification)
            edge(extractClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<String, String>("transfer-branch") {
            val handleTransfer by node<String, String>("handle-transfer") { userRequest ->
                "Transfer branch handled: $userRequest"
            }

            edge(nodeStart forwardTo handleTransfer)
            edge(handleTransfer forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<String, String>("analytics-branch") {
            val handleAnalytics by node<String, String>("handle-analytics") { userRequest ->
                "Analytics branch handled: $userRequest"
            }

            edge(nodeStart forwardTo handleAnalytics)
            edge(handleAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            (classifyRequest forwardTo transferBranch)
                .onCondition { classified -> classified.requestType == RequestType.Transfer }
                .transformed { classified -> classified.userRequest },
        )
        edge(
            (classifyRequest forwardTo analyticsBranch)
                .onCondition { classified -> classified.requestType == RequestType.Analytics }
                .transformed { classified -> classified.userRequest },
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(SYSTEM_PROMPT.trimIndent())
        .maxIterations(4)
        .graphStrategy(routerStrategy)
        .install(installExtraFeatures)
        .build()
}
