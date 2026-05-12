package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.json.JsonStructuredOutput
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

private fun classifyRequest(request: String): ClassifiedBankRequest {
    val lower = request.lowercase()
    val requestType = when {
        listOf("send", "transfer", "pay", "move money", "wire", "bank").any { it in lower } -> RequestType.Transfer
        else -> RequestType.Analytics
    }
    return ClassifiedBankRequest(requestType = requestType, userRequest = request)
}

private fun transferResponse(request: ClassifiedBankRequest): String =
    "Transfer branch handled: ${request.userRequest}"

private fun analyticsResponse(request: ClassifiedBankRequest): String =
    "Analytics branch handled: ${request.userRequest}"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val classifier = GraphAIAgent.create<String, ClassifiedBankRequest>(executor) {
        installExtraFeatures()
        nodeLLMRequestStructured(
            structuredOutput = JsonStructuredOutput(ClassifiedBankRequest.serializer()),
            prompt = { input ->
                system(
                    "Classify the banking request into exactly one of two types: Transfer or Analytics. " +
                        "Return the original user request verbatim in userRequest."
                )
                user(input)
            },
        )
    }

    return GraphAIAgent.create<String, String>(executor) {
        installExtraFeatures()
        node("classify") {
            classifier
        }
        node("transfer") { request: ClassifiedBankRequest ->
            transferResponse(request)
        }
        node("analytics") { request: ClassifiedBankRequest ->
            analyticsResponse(request)
        }
        edge("classify", "transfer") { result -> result.requestType == RequestType.Transfer }
        edge("classify", "analytics") { result -> result.requestType == RequestType.Analytics }
        entry("classify")
    }
}
