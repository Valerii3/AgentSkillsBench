package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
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
    val routerStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(name = "classify-request") {
            val nodeClassify by nodeLLMRequestStructured<ClassifiedBankRequest>(name = "classify")

            edge(nodeStart forwardTo nodeClassify)
            edge(
                nodeClassify forwardTo nodeFinish transformed { structuredResult ->
                    structuredResult.getOrThrow().structure
                },
            )
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val respondTransfer by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respondTransfer)
            edge(respondTransfer forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val respondAnalytics by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respondAnalytics)
            edge(respondAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            classifyRequest forwardTo transferBranch onCondition { classified ->
                classified.requestType == RequestType.Transfer
            },
        )
        edge(
            classifyRequest forwardTo analyticsBranch onCondition { classified ->
                classified.requestType == RequestType.Analytics
            },
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routerStrategy,
        systemPrompt = """
            You are a banking router.
            Classify each user banking request into exactly one type:
            - Transfer: requests about sending, moving, or transferring money.
            - Analytics: requests about analyzing transactions, spending, trends, or account activity.

            Return structured output only.
            Set userRequest to the original user request text verbatim.
        """.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}
