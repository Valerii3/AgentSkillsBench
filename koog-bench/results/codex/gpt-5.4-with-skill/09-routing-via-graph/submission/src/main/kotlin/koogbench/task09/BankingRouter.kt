package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.*
import ai.koog.agents.core.dsl.extension.*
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

private const val ROUTER_SYSTEM_PROMPT = """
You are a banking request router.
Classify each incoming request into exactly one requestType:
- Transfer: the user wants to send, transfer, pay, wire, or move money.
- Analytics: the user wants to review, inspect, summarize, explain, or analyze transactions or spending.

Return structured output matching ClassifiedBankRequest.
Set requestType to either Transfer or Analytics.
Copy the original user request into userRequest without changing its meaning.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routingStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(name = "classify-request") {
            val nodeStructured by nodeLLMRequestStructured<ClassifiedBankRequest>(name = "classify-structured")

            edge(nodeStart forwardTo nodeStructured)
            edge(
                nodeStructured forwardTo nodeFinish transformed { result ->
                    val classification = result.getOrThrow().structure
                    classification.copy(userRequest = agentInput)
                },
            )
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val nodeRespond by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled this request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo nodeRespond)
            edge(nodeRespond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val nodeRespond by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled this request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo nodeRespond)
            edge(nodeRespond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routingStrategy,
        systemPrompt = ROUTER_SYSTEM_PROMPT.trimIndent(),
        installFeatures = {
            installExtraFeatures()
        },
    )
}
