package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.RequestMetaInfo
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@LLMDescription("Structured banking request classification used for routing.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Which banking route should handle the request: Transfer or Analytics.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request preserved verbatim or as a faithful close restatement.")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(name = "classify-request") {
            val toUserMessage by node<String, Message.User>(name = "to-user-message") { request ->
                Message.User(content = request, metaInfo = RequestMetaInfo.Empty)
            }
            val classifyStructured by nodeLLMRequestStructured<ClassifiedBankRequest>()
            val unwrapClassification by node<Result<ai.koog.prompt.structure.StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                name = "unwrap-classification",
            ) { result ->
                result.getOrThrow().data
            }

            edge(nodeStart forwardTo toUserMessage)
            edge(toUserMessage forwardTo classifyStructured)
            edge(classifyStructured forwardTo unwrapClassification)
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val transferResponse by node<ClassifiedBankRequest, String>(name = "transfer-response") { request ->
                "Transfer branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo transferResponse)
            edge(transferResponse forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val analyticsResponse by node<ClassifiedBankRequest, String>(name = "analytics-response") { request ->
                "Analytics branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo analyticsResponse)
            edge(analyticsResponse forwardTo nodeFinish)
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

    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
            You are a banking router.
            Classify each user request into exactly one requestType:
            - Transfer: sending, wiring, paying, moving, or transferring money.
            - Analytics: reviewing, analyzing, summarizing, or inspecting transactions, spending, balances, or trends.

            Return only structured output matching ClassifiedBankRequest.
            Preserve the original request in userRequest.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        id = "koogbench-task09",
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = strategy,
        installFeatures = installExtraFeatures,
    )
}
