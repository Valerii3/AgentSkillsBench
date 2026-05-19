package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.ext.agent.subgraph
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.StructureFixingParser
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("A classified banking request for routing.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the request is for money transfer or analytics.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request text.")
    val userRequest: String,
)

@LLMDescription("Transfer-related helper tools.")
class TransferTools : ToolSet {
    @Tool("transfer_helper")
    @LLMDescription("Returns a transfer helper acknowledgement.")
    fun transferHelper(): String = "transfer-helper"
}

@LLMDescription("Analytics-related helper tools.")
class AnalyticsTools : ToolSet {
    @Tool("analytics_helper")
    @LLMDescription("Returns an analytics helper acknowledgement.")
    fun analyticsHelper(): String = "analytics-helper"
}

private val fixingParser = StructureFixingParser(
    fixingModel = OpenAIModels.Chat.GPT4oMini,
    retries = 1,
)

private val bankingRouter = strategy<String, String>("banking-router") {
    val classifyRequest by subgraph<String, ClassifiedBankRequest>(
        name = "classifyRequest",
        tools = emptyList(),
    ) {
        val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
            fixingParser = fixingParser,
        )

        edge(nodeStart forwardTo classify)
        edge(
            classify forwardTo nodeFinish
                onCondition { it.isSuccess }
                transformed { it.getOrThrow().structure },
        )
    }

    val transferMoney by subgraph<ClassifiedBankRequest, String>(
        name = "transferMoney",
        tools = listOf(TransferTools()),
    ) {
        val runTransfer by node<ClassifiedBankRequest, String> { _ ->
            "Transfer done"
        }

        edge(nodeStart forwardTo runTransfer)
        edge(runTransfer forwardTo nodeFinish)
    }

    val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
        name = "transactionAnalysis",
        tools = listOf(AnalyticsTools()),
    ) {
        val runAnalytics by node<ClassifiedBankRequest, String> { _ ->
            "Analytics done"
        }

        edge(nodeStart forwardTo runAnalytics)
        edge(runAnalytics forwardTo nodeFinish)
    }

    edge(nodeStart forwardTo classifyRequest)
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent<String, String>(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
    strategy = bankingRouter,
) {
    installExtraFeatures()
}
