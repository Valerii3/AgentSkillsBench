package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequestOnlyCallingTools
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.serialization.TypeToken
import kotlin.time.Clock

private const val AGENT_ID = "tone-analyzer-agent"
private const val SYSTEM_PROMPT = """
    You analyze the tone of a short user text.
    Choose exactly one matching tone tool: positive_tone_analyzer, negative_tone_analyzer, or neutral_tone_analyzer.
    After the tool result, reply with one short natural-language sentence naming the tone.
""".trimIndent()

@LLMDescription("Tools for analyzing text tone.")
class ToneToolSet : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Use when the text has a positive tone. Returns text that states the tone is positive.")
    fun positiveToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Use when the text has a negative tone. Returns text that states the tone is negative.")
    fun negativeToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Use when the text has a neutral tone. Returns text that states the tone is neutral.")
    fun neutralToneAnalyzer(
        @LLMDescription("Text to analyze.") text: String,
    ): String = "The text has a neutral tone."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = LLModel(LLMProvider.OpenAI, "gpt-4o-mini")
    val agentConfig = AIAgentConfig
        .builder()
        .model(model)
        .prompt(
            prompt(AGENT_ID) {
                system(SYSTEM_PROMPT)
            },
        )
        .maxAgentIterations(8)
        .build()

    val toolRegistry = ToolRegistry {
        tools(ToneToolSet())
    }

    val agentStrategy = strategy<String, String>(AGENT_ID, ToolSelectionStrategy.ALL) {
        val requestTone by nodeLLMRequestOnlyCallingTools("requestTone")
        val executeToneTool by nodeExecuteTool("executeToneTool")
        val sendToneToolResult by nodeLLMSendToolResult("sendToneToolResult")

        edge(nodeStart forwardTo requestTone)
        edge(requestTone forwardTo nodeFinish onAssistantMessage { true })
        edge(requestTone forwardTo executeToneTool onToolCall { true })
        edge(executeToneTool forwardTo sendToneToolResult)
        edge(sendToneToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToneToolResult forwardTo executeToneTool onToolCall { true })
    }

    return GraphAIAgent(
        TypeToken.of(String::class.java),
        TypeToken.of(String::class.java),
        executor,
        agentConfig,
        agentStrategy,
        toolRegistry,
        AGENT_ID,
        Clock.System,
        installExtraFeatures,
    )
}
