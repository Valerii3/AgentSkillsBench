package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.strategy
import ai.koog.agents.core.dsl.nodeFinish
import ai.koog.agents.core.dsl.nodeStart
import ai.koog.agents.core.dsl.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.onCondition
import ai.koog.agents.core.tools.tool
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable
import ai.koog.prompt.structure.LLMDescription

@Serializable
enum class RequestType {
    @LLMDescription("User wants money moved to another account or recipient")
    Transfer,

    @LLMDescription("User wants transaction summaries or spending analysis")
    Analytics,
}

@Serializable
data class ClassifiedBankRequest(
    @LLMDescription("The routing decision for the request")
    val requestType: RequestType,
    @LLMDescription("Original user request text")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = strategy("banking-router") {
    installExtraFeatures()

    val classifyRequest = nodeLLMRequestStructured<ClassifiedBankRequest>(executor) {
        system("Classify the bank request as either Transfer or Analytics.")
    }

    val transferMoney = node<String, String> {
        tool("transfer_tool") { input: String -> "transfer_tool:$input" }
        handle { _, _ -> "Transfer done" }
    }

    val transactionAnalysis = node<String, String> {
        tool("analysis_tool") { input: String -> "analysis_tool:$input" }
        handle { _, _ -> "Analytics done" }
    }

    nodeStart then classifyRequest
    classifyRequest onCondition { it.requestType == RequestType.Transfer } then transferMoney
    classifyRequest onCondition { it.requestType == RequestType.Analytics } then transactionAnalysis
    transferMoney then nodeFinish
    transactionAnalysis then nodeFinish
}
