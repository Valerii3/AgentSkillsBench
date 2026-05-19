package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import kotlinx.serialization.Serializable
import io.mockk.mockk

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(val requestType: RequestType, val userRequest: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routingStrategy = strategy<String, String>("banking-router") {
        val nodeClassify by nodeLLMRequestStructured<ClassifiedBankRequest>()

        val nodeTransfer by node<ClassifiedBankRequest, String>("transfer_branch") { _ ->
            "Transfer"
        }

        val nodeAnalytics by node<ClassifiedBankRequest, String>("analytics_branch") { _ ->
            "Analytics"
        }

        edge(nodeStart forwardTo nodeClassify)
        edge(nodeClassify forwardTo nodeTransfer onCondition { it.requestType == RequestType.Transfer })
        edge(nodeClassify forwardTo nodeAnalytics onCondition { it.requestType == RequestType.Analytics })
        edge(nodeTransfer forwardTo nodeFinish)
        edge(nodeAnalytics forwardTo nodeFinish)
    }

    val mockModel = mockk<LLModel>(relaxed = true)

    val agent = AIAgent(
        promptExecutor = executor,
        llmModel = mockModel,
        strategy = routingStrategy,
        systemPrompt = """
            You are a banking request classifier. When given a user request, classify it as either:
            - "Transfer" if it's about sending money, payments, or transfers
            - "Analytics" if it's about analyzing, reviewing, or understanding transactions

            Respond only with valid JSON matching the ClassifiedBankRequest schema.
        """.trimIndent(),
        installFeatures = installExtraFeatures
    )

    return agent
}
