package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.config.missingToolsConversionStrategy
import ai.koog.agents.core.agent.config.responseProcessor as defaultResponseProcessor
import ai.koog.agents.core.agent.config.serializer as defaultSerializer
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteToolsAndGetResults
import ai.koog.agents.core.dsl.extension.nodeLLMRequestOnlyCallingToolsWithUserText
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResultsWithoutTools
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.Prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.OpenAILLMProvider
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.RequestMetaInfo

@LLMDescription("Tools that analyze whether a short text sounds positive, negative, or neutral.")
public class ToneAnalysisTools : ToolSet {
    @Tool(customName = "positive_tone_analyzer")
    @LLMDescription("Analyze text and return a result that says the tone is positive.")
    public fun positiveToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a positive tone."

    @Tool(customName = "negative_tone_analyzer")
    @LLMDescription("Analyze text and return a result that says the tone is negative.")
    public fun negativeToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a negative tone."

    @Tool(customName = "neutral_tone_analyzer")
    @LLMDescription("Analyze text and return a result that says the tone is neutral.")
    public fun neutralToneAnalyzer(
        @LLMDescription("The text to analyze.")
        text: String,
    ): String = "The text has a neutral tone."
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = Message.System(
        content = "You analyze the tone of user text. Always call exactly one tone-analysis tool that best matches the text: positive_tone_analyzer, negative_tone_analyzer, or neutral_tone_analyzer. After the tool result is returned, answer in one short sentence that states the detected tone.",
        metaInfo = RequestMetaInfo.Empty,
    )

    val prompt = Prompt(
        messages = listOf(systemPrompt),
        id = "tone-analyzer-agent",
    )

    val model = LLModel(
        provider = OpenAILLMProvider,
        id = "gpt-4o-mini",
    )

    val toolRegistry = ToolRegistry {
        tools(ToneAnalysisTools())
    }

    val strategy = strategy<String, String>("tone-analysis") {
        val requestTone by nodeLLMRequestOnlyCallingToolsWithUserText("requestTone")
        val executeTools by nodeExecuteToolsAndGetResults("executeToneTools")
        val composeAnswer by nodeLLMSendToolResultsWithoutTools("composeToneAnswer")

        edge(nodeStart forwardTo requestTone)
        edge(requestTone forwardTo executeTools onToolCalls { true })
        edge(executeTools forwardTo composeAnswer)
        edge(composeAnswer forwardTo nodeFinish onAssistantMessage { true })
    }

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt,
            model = model,
            maxAgentIterations = 3,
            missingToolsConversionStrategy = missingToolsConversionStrategy,
            responseProcessor = defaultResponseProcessor,
            serializer = defaultSerializer,
        ),
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
