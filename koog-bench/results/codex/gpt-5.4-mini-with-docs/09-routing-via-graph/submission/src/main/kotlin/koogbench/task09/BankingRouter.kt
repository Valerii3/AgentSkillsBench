package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("RequestType")
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("A classified banking request with the original user request text.")
data class ClassifiedBankRequest(
    @property:LLMDescription("The classified request type.")
    val requestType: RequestType,
    @property:LLMDescription("The original natural language request from the user.")
    val userRequest: String,
)

private const val BANKING_ROUTER_PROMPT = """
    You are a banking request router.
    Classify the user's request into exactly one of these categories:
    - Transfer: requests about sending, transferring, paying, or moving money.
    - Analytics: requests about analyzing transactions, spending, summaries, or reports.
    
    Preserve the user's original text in the userRequest field.
""".trimIndent()

private fun buildBankingStrategy() = strategy<
    String,
    String
>("banking-routing-via-graph") {
    val classifyRequest by subgraph<String, Result<StructuredResponse<ClassifiedBankRequest>>>(
        name = "classify-request"
    ) {
        val requestClassification by nodeLLMRequestStructured<ClassifiedBankRequest>(
            name = "request-classification",
            examples = listOf(
                ClassifiedBankRequest(
                    requestType = RequestType.Transfer,
                    userRequest = "Send 25 euros to Daniel for dinner at the restaurant."
                ),
                ClassifiedBankRequest(
                    requestType = RequestType.Analytics,
                    userRequest = "Show me transaction analytics for last month."
                )
            )
        )

        edge(nodeStart forwardTo requestClassification)
        edge(requestClassification forwardTo nodeFinish)
    }

    val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
        val transferResponse by node<ClassifiedBankRequest, String> { request ->
            "Transfer branch handled the request: ${request.userRequest}"
        }

        edge(nodeStart forwardTo transferResponse)
        edge(transferResponse forwardTo nodeFinish)
    }

    val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
        val analyticsResponse by node<ClassifiedBankRequest, String> { request ->
            "Analytics branch handled the request: ${request.userRequest}"
        }

        edge(nodeStart forwardTo analyticsResponse)
        edge(analyticsResponse forwardTo nodeFinish)
    }

    edge(nodeStart forwardTo classifyRequest)
    edge(
        classifyRequest forwardTo transferBranch
            onCondition {
                it.isSuccess && it.getOrThrow().data.requestType == RequestType.Transfer
            }
            transformed { it.getOrThrow().data }
    )
    edge(
        classifyRequest forwardTo analyticsBranch
            onCondition {
                it.isSuccess && it.getOrThrow().data.requestType == RequestType.Analytics
            }
            transformed { it.getOrThrow().data }
    )
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
    systemPrompt = BANKING_ROUTER_PROMPT,
    strategy = buildBankingStrategy(),
) {
    installExtraFeatures()
}
