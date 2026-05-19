package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools that identify whether a short text has a positive, negative, or neutral tone.")
public class ToneAnalyzerTools : ToolSet {
    @Tool("positive_tone_analyzer")
    @LLMDescription("Use this when the text sounds positive, upbeat, appreciative, excited, or encouraging.")
    public fun positiveToneAnalyzer(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool("negative_tone_analyzer")
    @LLMDescription("Use this when the text sounds negative, unhappy, critical, frustrated, angry, or discouraging.")
    public fun negativeToneAnalyzer(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool("neutral_tone_analyzer")
    @LLMDescription("Use this when the text is balanced, factual, mixed, or does not clearly express positive or negative tone.")
    public fun neutralToneAnalyzer(
        @LLMDescription("The text whose tone should be analyzed.")
        text: String,
    ): String = "The text has a neutral tone."
}

private fun createToolRegistry(): ToolRegistry = ToolRegistry {
    tools(ToneAnalyzerTools().asTools())
}

private val toneStrategy = strategy<String, String>("tone-analysis") {
    val requestTool by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestTool)
    edge(requestTool forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo executeTool onToolCall { true })
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("tone-analyzer") {
            system(
                """
                You analyze the tone of a single user-provided text.
                You must call exactly one tool before answering:
                - positive_tone_analyzer
                - negative_tone_analyzer
                - neutral_tone_analyzer

                Choose the one tool that best matches the user's text, pass the full original text as the `text` argument,
                then write a short natural-language answer that states the detected tone.
                Do not ask follow-up questions.
                """.trimIndent(),
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = toneStrategy,
        toolRegistry = createToolRegistry(),
        installFeatures = installExtraFeatures,
    )
}
