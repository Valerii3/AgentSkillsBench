package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.StructureFixingParser
import kotlinx.serialization.Serializable

enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@LLMDescription("Structured classification of a banking request.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the request is about sending money or analyzing transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request, preserved verbatim.")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val fixingParser = StructureFixingParser(
        model = OpenAIModels.Chat.GPT4oMini,
        retries = 2,
    )

    val routingStrategy = strategy<String, String>("banking-router") {
        val classify by subgraph<String, ClassifiedBankRequest>(
            name = "classify-request",
        ) {
            val buildPrompt by node<String, String> { input ->
                """
                Classify the banking request into one of two types:
                - Transfer: sending or moving money.
                - Analytics: analyzing transactions, balances, spending, or account activity.

                Return a structured ClassifiedBankRequest with:
                - requestType
                - userRequest (copy the original request exactly)

                User request: $input
                """.trimIndent()
            }

            val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "bank-request-classifier",
                fixingParser = fixingParser,
            )

            edge(nodeStart forwardTo buildPrompt)
            edge(buildPrompt forwardTo classifyRequest)
            edge(
                classifyRequest forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().data }
            )
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(
            name = "transfer-branch",
        ) {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(
            name = "analytics-branch",
        ) {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classify)
        edge(
            classify forwardTo transferBranch
                onCondition { it.requestType == RequestType.Transfer }
        )
        edge(
            classify forwardTo analyticsBranch
                onCondition { it.requestType == RequestType.Analytics }
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routingStrategy,
        systemPrompt = """
            You are a banking router.
            Classify requests into the exact enum values Transfer or Analytics.
            Transfer is for sending or moving money.
            Analytics is for analyzing transactions, balances, or spending.
            Preserve the original request in userRequest.
        """.trimIndent(),
    ) {
        installExtraFeatures()
    }
}
