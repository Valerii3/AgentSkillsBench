package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.StructureFixingParser
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@LLMDescription("Structured classification of a banking request for routing.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the request is about sending money or analyzing transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original user banking request, preserved as text.")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val fixingParser = StructureFixingParser(
        fixingModel = OpenAIModels.Chat.GPT4oMini,
        retries = 2,
    )

    val routingStrategy = strategy<String, String>("banking-router") {
        val classificationBranch by subgraph<String, ClassifiedBankRequest>(name = "classificationBranch") {
            val prepareClassificationPrompt by node<String, String>("prepareClassificationPrompt") { request ->
                """
                Classify this banking request and return JSON matching ClassifiedBankRequest.

                Choose `Transfer` when the request is about sending, moving, wiring, or paying money.
                Choose `Analytics` when the request is about transactions, spending analysis, summaries, trends, or reporting.

                Copy the original request into `userRequest`.

                Request:
                $request
                """.trimIndent()
            }

            val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classifyRequest",
                fixingParser = fixingParser,
            )

            val unwrapClassification by node<Result<ai.koog.prompt.structure.StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>("unwrapClassification") { result ->
                result.getOrThrow().structure
            }

            edge(nodeStart forwardTo prepareClassificationPrompt)
            edge(prepareClassificationPrompt forwardTo classifyRequest)
            edge(classifyRequest forwardTo unwrapClassification)
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transferBranch") {
            val respond by node<ClassifiedBankRequest, String>("respondTransfer") { classified ->
                "Transfer branch handled request: ${classified.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analyticsBranch") {
            val respond by node<ClassifiedBankRequest, String>("respondAnalytics") { classified ->
                "Analytics branch handled request: ${classified.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classificationBranch)

        edge(
            classificationBranch forwardTo transferBranch
                onCondition { classified -> classified.requestType == RequestType.Transfer },
        )

        edge(
            classificationBranch forwardTo analyticsBranch
                onCondition { classified -> classified.requestType == RequestType.Analytics },
        )

        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routingStrategy,
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = """
            You route banking requests.
            First classify the request with structured output.
            Then run only the matching branch.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
