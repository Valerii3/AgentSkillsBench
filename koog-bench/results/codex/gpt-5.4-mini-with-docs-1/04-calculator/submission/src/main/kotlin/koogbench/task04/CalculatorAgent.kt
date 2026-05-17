package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for basic calculator operations")
class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    @LLMDescription("Adds two numbers and returns the sum as text.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    @LLMDescription("Subtracts the second number from the first and returns the difference as text.")
    fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    @LLMDescription("Multiplies two numbers and returns the product as text.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    @LLMDescription("Divides the first number by the second and returns the quotient as text.")
    fun divide(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a / b).toString()
}

private val calculatorTools = CalculatorTools()

private val calculatorStrategy = strategy<String, String>("calculator-agent") {
    val requestLLM by nodeLLMRequestMultiple()
    val executeMultipleTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendMultipleToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo requestLLM)
    edge((requestLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((requestLLM forwardTo executeMultipleTools) onMultipleToolCalls { true })
    edge(executeMultipleTools forwardTo sendMultipleToolResults)
    edge((sendMultipleToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((sendMultipleToolResults forwardTo executeMultipleTools) onMultipleToolCalls { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a calculator assistant. Use the provided tools for every arithmetic operation. " +
            "For multi-step problems, chain tool results when needed and request independent calculations in parallel " +
            "when possible. Respond in natural language and do not do arithmetic directly in the final text.",
        strategy = calculatorStrategy,
        toolRegistry = ToolRegistry {
            tools(calculatorTools)
        },
    ) {
        installExtraFeatures()
    }
}
