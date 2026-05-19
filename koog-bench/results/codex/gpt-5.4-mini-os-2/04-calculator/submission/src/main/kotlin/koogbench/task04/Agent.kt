package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

public class CalculatorTools : ToolSet {
    @Tool
    public fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    public fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    public fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    public fun divide(a: Float, b: Float): String = (a / b).toString()
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge((executeTools forwardTo sendToolResults))
    edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
    edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools().asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a calculator assistant. Use the provided tools for all arithmetic.",
        toolRegistry = toolRegistry,
        strategy = calculatorStrategy,
    ) {
        installExtraFeatures()
    }
}
