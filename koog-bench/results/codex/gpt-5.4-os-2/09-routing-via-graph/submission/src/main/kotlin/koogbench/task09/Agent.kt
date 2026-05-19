package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.StructureFixingParser
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("Classification result for a banking user request.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the request is a money transfer or analytics question.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request that should be handled by the selected branch.")
    val userRequest: String,
)

class TransferTools : ToolSet {
    @Tool
    @LLMDescription("Executes a money transfer request.")
    fun executeTransfer(
        @LLMDescription("The transfer request to execute.")
        request: String,
    ): String = "Transfer tool handled: $request"
}

class AnalyticsTools : ToolSet {
    @Tool
    @LLMDescription("Analyzes a transaction analytics request.")
    fun analyzeTransactions(
        @LLMDescription("The analytics request to analyze.")
        request: String,
    ): String = "Analytics tool handled: $request"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val llmModel = OpenAIModels.Chat.GPT4oMini
    val classifierFixingParser = StructureFixingParser(
        model = llmModel,
        retries = 2,
    )

    val bankingRouter = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(
            name = "classifyRequest",
            tools = emptyList<ToolSet>(),
        ) {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classifyRequestStructured",
                fixingParser = classifierFixingParser,
            )
            val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                "unwrapClassification",
            ) { result ->
                result.getOrThrow().data
            }

            edge(nodeStart forwardTo classify)
            edge(classify forwardTo unwrapClassification onCondition { it.isSuccess })
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferMoney by subgraph<ClassifiedBankRequest, String>(
            name = "transferMoney",
            tools = listOf(TransferTools()),
        ) {
            val completeTransfer by node<ClassifiedBankRequest, String>("completeTransfer") { classified ->
                "Transfer branch ran for: ${classified.userRequest}"
            }

            edge(nodeStart forwardTo completeTransfer)
            edge(completeTransfer forwardTo nodeFinish)
        }

        val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
            name = "transactionAnalysis",
            tools = listOf(AnalyticsTools()),
        ) {
            val completeAnalysis by node<ClassifiedBankRequest, String>("completeAnalysis") { classified ->
                "Analytics branch ran for: ${classified.userRequest}"
            }

            edge(nodeStart forwardTo completeAnalysis)
            edge(completeAnalysis forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferMoney onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo transactionAnalysis onCondition { it.requestType == RequestType.Analytics })
        edge(transferMoney forwardTo nodeFinish)
        edge(transactionAnalysis forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        llmModel = llmModel,
        systemPrompt = """
            You are a banking router.
            Classify the user's request as either Transfer or Analytics.
            Preserve the original request in userRequest.
            Return only structured data when the classifier node asks for it.
        """.trimIndent(),
        strategy = bankingRouter,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
