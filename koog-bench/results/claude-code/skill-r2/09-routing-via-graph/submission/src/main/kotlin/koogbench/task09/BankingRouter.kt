package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(val requestType: RequestType, val userRequest: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.stateful<String, String> {
        installExtraFeatures()

        // Classification node that uses structured output to determine request type
        val classifyNode = statefulNode("classify") { input: String ->
            val classifyPrompt = """
                You are a banking request classifier. Analyze this user request and determine if it's about:
                1. Transfer: Any request related to sending money, transfers, payments, or fund transfers
                2. Analytics: Any request related to analyzing transactions, checking balances, transaction history, or account analysis

                User request: "$input"

                Classify this request and respond with valid JSON.
            """.trimIndent()

            executor.nodeLLMRequestStructured<ClassifiedBankRequest>(
                classifyPrompt,
                "Classify the banking request"
            )
        }

        // Transfer branch node
        val transferNode = statefulNode("transfer") { classified: ClassifiedBankRequest ->
            val transferPrompt = """
                This is a money transfer request: "${classified.userRequest}"
                Process this transfer request and provide a brief confirmation.
                Include the word "Transfer" in your response to indicate this branch handled it.
            """.trimIndent()

            val response = executor.nodeLLMRequest(
                transferPrompt,
                "Handle transfer request"
            )
            "Transfer: $response"
        }

        // Analytics branch node
        val analyticsNode = statefulNode("analytics") { classified: ClassifiedBankRequest ->
            val analyticsPrompt = """
                This is a transaction analysis request: "${classified.userRequest}"
                Process this analytics request and provide relevant information.
                Include the word "Analytics" in your response to indicate this branch handled it.
            """.trimIndent()

            val response = executor.nodeLLMRequest(
                analyticsPrompt,
                "Handle analytics request"
            )
            "Analytics: $response"
        }

        // Set the starting node
        startingNode = classifyNode

        // Conditional routing based on classification result
        classifyNode.then { classified ->
            when (classified.requestType) {
                RequestType.Transfer -> transferNode
                RequestType.Analytics -> analyticsNode
            }
        }

        // Mark terminal nodes
        transferNode.finish { it }
        analyticsNode.finish { it }
    }
}
