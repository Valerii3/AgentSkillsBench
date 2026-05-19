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
    return GraphAIAgent.builder(executor)
        .graph {
            // Input: user request
            input<String>()

            // Step 1: Classification with structured output
            node<String, ClassifiedBankRequest>("classify") { userRequest ->
                nodeLLMRequestStructured<ClassifiedBankRequest>(
                    prompt = """
                        Classify the banking request as Transfer or Analytics.
                        - Transfer: sending money, payments, transfers
                        - Analytics: transaction analysis, history, statistics
                        Request: $userRequest
                    """.trimIndent()
                )
            }

            // Step 2: Transfer subgraph
            subgraph<ClassifiedBankRequest, String>("transfer_handler") {
                input<ClassifiedBankRequest>()
                node<ClassifiedBankRequest, String>("transfer_process") { "Transfer" }
                output<String>()
            }

            // Step 3: Analytics subgraph
            subgraph<ClassifiedBankRequest, String>("analytics_handler") {
                input<ClassifiedBankRequest>()
                node<ClassifiedBankRequest, String>("analytics_process") { "Analytics" }
                output<String>()
            }

            // Step 4: Route to the correct branch
            node<ClassifiedBankRequest, String>("route") { classified ->
                when (classified.requestType) {
                    RequestType.Transfer -> "Transfer"
                    RequestType.Analytics -> "Analytics"
                }
            }

            // Output: routing result
            output<String>()
        }
        .features {
            installExtraFeatures()
        }
        .build()
}
