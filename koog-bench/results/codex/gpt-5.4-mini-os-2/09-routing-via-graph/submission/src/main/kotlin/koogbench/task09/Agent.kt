package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.withSystemPrompt
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.asUserMessage
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@LLMDescription("Classifies a banking request into a routing branch.")
data class ClassifiedBankRequest(
    @property:LLMDescription("The selected routing branch for the request.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request text.")
    val userRequest: String,
)

@LLMDescription("Tools available to the transfer branch.")
class TransferBranchTools : ToolSet {
    @Tool
    @LLMDescription("Returns a stable marker for the transfer branch.")
    fun transferBranchMarker(): String = "transfer-branch-tool"
}

@LLMDescription("Tools available to the analytics branch.")
class AnalyticsBranchTools : ToolSet {
    @Tool
    @LLMDescription("Returns a stable marker for the analytics branch.")
    fun analyticsBranchMarker(): String = "analytics-branch-tool"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val classificationConfig = StructuredRequestConfig<ClassifiedBankRequest>(
        default = StructuredRequest.Manual(JsonStructure.create<ClassifiedBankRequest>()),
    )

    val bankingRouter = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(name = "classifyRequest") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
                config = classificationConfig,
            )

            edge(nodeStart forwardTo classify asUserMessage { it })
            edge(
                classify forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().data },
            )
        }

        val transferMoney by subgraph<ClassifiedBankRequest, String>(
            name = "transferMoney",
            tools = TransferBranchTools().asTools(),
        ) {
            val completeTransfer by node<ClassifiedBankRequest, String> { _ ->
                "Transfer done"
            }

            edge(nodeStart forwardTo completeTransfer)
            edge(completeTransfer forwardTo nodeFinish)
        }

        val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
            name = "transactionAnalysis",
            tools = AnalyticsBranchTools().asTools(),
        ) {
            val completeAnalysis by node<ClassifiedBankRequest, String> { _ ->
                "Analytics done"
            }

            edge(nodeStart forwardTo completeAnalysis)
            edge(completeAnalysis forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest asUserMessage { it })
        edge(
            classifyRequest forwardTo transferMoney
                onCondition { it.requestType == RequestType.Transfer },
        )
        edge(
            classifyRequest forwardTo transactionAnalysis
                onCondition { it.requestType == RequestType.Analytics },
        )
        edge(transferMoney forwardTo nodeFinish)
        edge(transactionAnalysis forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = withSystemPrompt(
            prompt = "Classify banking requests and route them to the correct branch.",
            maxAgentIterations = 3,
        ),
        strategy = bankingRouter,
        installFeatures = installExtraFeatures,
    )
}
