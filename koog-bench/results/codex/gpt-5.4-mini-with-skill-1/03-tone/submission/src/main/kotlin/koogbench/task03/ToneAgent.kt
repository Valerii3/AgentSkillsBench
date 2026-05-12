package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import kotlinx.serialization.Serializable

class PositiveToneAnalyzerTool : SimpleTool<PositiveToneAnalyzerTool.Args>(
    argsSerializer = Args.serializer(),
    name = "positive_tone_analyzer",
    description = "Analyze whether the provided text has a positive tone."
) {
    @Serializable
    data class Args(
        val text: String,
    )

    override suspend fun execute(args: Args): String = "The text has a positive tone."
}

class NegativeToneAnalyzerTool : SimpleTool<NegativeToneAnalyzerTool.Args>(
    argsSerializer = Args.serializer(),
    name = "negative_tone_analyzer",
    description = "Analyze whether the provided text has a negative tone."
) {
    @Serializable
    data class Args(
        val text: String,
    )

    override suspend fun execute(args: Args): String = "The text has a negative tone."
}

class NeutralToneAnalyzerTool : SimpleTool<NeutralToneAnalyzerTool.Args>(
    argsSerializer = Args.serializer(),
    name = "neutral_tone_analyzer",
    description = "Analyze whether the provided text has a neutral tone."
) {
    @Serializable
    data class Args(
        val text: String,
    )

    override suspend fun execute(args: Args): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(PositiveToneAnalyzerTool())
        tool(NegativeToneAnalyzerTool())
        tool(NeutralToneAnalyzerTool())
    }

    val strategy = strategy<String, String>("tone-analyzer") {
        val nodeLLM by nodeLLMRequest(
            name = "chooseToneTool",
            allowToolCalls = true,
        )
        val nodeExecTool by nodeExecuteTool(name = "executeToneTool")
        val nodeSendResult by nodeLLMSendToolResult(name = "sendToneToolResult")

        edge(nodeStart forwardTo nodeLLM)
        edge(nodeLLM forwardTo nodeExecTool onToolCall { true })
        edge(nodeLLM forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeExecTool forwardTo nodeSendResult)
        edge(nodeSendResult forwardTo nodeExecTool onToolCall { true })
        edge(nodeSendResult forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = resolveModel(executor),
        strategy = strategy,
        toolRegistry = toolRegistry,
        systemPrompt = """
            You analyze the tone of user-provided text.
            Decide whether it is positive, negative, or neutral.
            Call exactly one matching tool and pass the original user text as the `text` argument.
            After the tool result, return a short natural-language sentence that includes the detected tone.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}

private fun resolveModel(executor: PromptExecutor): LLModel {
    val reflectedModel = findModelValue(executor)

    if (reflectedModel != null) {
        return reflectedModel
    }

    return LLModel(
        provider = LLMProvider.OpenAI,
        id = "gpt-4o-mini",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Tools,
            LLMCapability.Temperature,
        ),
        contextLength = 128_000L,
        maxOutputTokens = 1_024L,
    )
}

private fun findModelValue(executor: Any): LLModel? {
    var currentClass: Class<*>? = executor.javaClass
    while (currentClass != null) {
        val methodModel = currentClass.methods.asSequence()
            .filter { method ->
                method.parameterCount == 0 && LLModel::class.java.isAssignableFrom(method.returnType)
            }
            .sortedBy { method ->
                when (method.name) {
                    "model", "llmModel", "defaultModel", "primaryModel" -> 0
                    else -> 1
                }
            }
            .firstOrNull()
            ?.let { method ->
                runCatching {
                    method.isAccessible = true
                    method.invoke(executor) as? LLModel
                }.getOrNull()
            }

        if (methodModel != null) {
            return methodModel
        }

        val fieldModel = currentClass.declaredFields.asSequence()
            .filter { field -> LLModel::class.java.isAssignableFrom(field.type) }
            .sortedBy { field ->
                when (field.name) {
                    "model", "llmModel", "defaultModel", "primaryModel" -> 0
                    else -> 1
                }
            }
            .firstOrNull()
            ?.let { field ->
                runCatching {
                    field.isAccessible = true
                    field.get(executor) as? LLModel
                }.getOrNull()
            }

        if (fieldModel != null) {
            return fieldModel
        }

        currentClass = currentClass.superclass
    }

    return null
}
