package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.onCondition
import ai.koog.agents.core.dsl.extension.subgraph
import ai.koog.agents.core.dsl.extension.transformed
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@LLMDescription("A banking request classified into one of the supported branches.")
data class ClassifiedBankRequest(
    @property:LLMDescription("The branch that should handle the request.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request text.")
    val userRequest: String,
)

@LLMDescription("Tools that belong to the transfer branch.")
class TransferMoneyTools : ToolSet {
    @Tool
    @LLMDescription("Reports that the transfer tool is available.")
    fun prepareTransfer(): String = "Transfer tool ready"
}

@LLMDescription("Tools that belong to the analytics branch.")
class AnalyticsTools : ToolSet {
    @Tool
    @LLMDescription("Reports that the analytics tool is available.")
    fun prepareAnalytics(): String = "Analytics tool ready"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val bankingRouterStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(
            name = "classifyRequest",
        ) {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>()

            edge(nodeStart forwardTo classify)
            edge(
                classify forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().structure },
            )
        }

        val transferMoney by subgraph<String, String>(
            name = "transferMoney",
            tools = listOf(TransferMoneyTools()),
        ) {
            val completeTransfer by node<String, String> { _ ->
                "Transfer done"
            }

            edge(nodeStart forwardTo completeTransfer)
            edge(completeTransfer forwardTo nodeFinish)
        }

        val transactionAnalysis by subgraph<String, String>(
            name = "transactionAnalysis",
            tools = listOf(AnalyticsTools()),
        ) {
            val completeAnalysis by node<String, String> { _ ->
                "Analytics done"
            }

            edge(nodeStart forwardTo completeAnalysis)
            edge(completeAnalysis forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            classifyRequest forwardTo transferMoney
                onCondition { it.requestType == RequestType.Transfer }
                transformed { it.userRequest },
        )
        edge(
            classifyRequest forwardTo transactionAnalysis
                onCondition { it.requestType == RequestType.Analytics }
                transformed { it.userRequest },
        )
        edge(transferMoney forwardTo nodeFinish)
        edge(transactionAnalysis forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = bankingRouterStrategy,
    ) {
        installExtraFeatures()
    }
}
