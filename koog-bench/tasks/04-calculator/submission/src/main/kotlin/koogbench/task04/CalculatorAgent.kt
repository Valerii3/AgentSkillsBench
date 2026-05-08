package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

private const val SYSTEM_PROMPT = """
    You are a calculator agent.
    Use the arithmetic tools for every calculation instead of doing arithmetic in your head.
    For multi-step expressions, break them into the needed tool calls.
    If several independent calculations are needed, call the tools in parallel when possible.
    Return a concise natural-language answer with the final result.
""".trimIndent()

@LLMDescription("Calculator tools for addition, subtraction, multiplication, and division.")
class CalculatorToolSet : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the sum as text.")
    fun plus(
        @LLMDescription("Left operand.") a: Float,
        @LLMDescription("Right operand.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts the second number from the first and returns the difference as text.")
    fun minus(
        @LLMDescription("Left operand.") a: Float,
        @LLMDescription("Right operand.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers and returns the product as text.")
    fun multiply(
        @LLMDescription("Left operand.") a: Float,
        @LLMDescription("Right operand.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides the first number by the second and returns the quotient as text.")
    fun divide(
        @LLMDescription("Left operand.") a: Float,
        @LLMDescription("Right operand.") b: Float,
    ): String = (a / b).toString()
}

private fun calculatorToolRegistry(): ToolRegistry = ToolRegistry {
    tools(CalculatorToolSet())
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendToolResults)
    edge(sendToolResults forwardTo nodeFinish onAssistantMessage { true })
    edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = calculatorToolRegistry()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = calculatorStrategy,
        toolRegistry = toolRegistry,
        systemPrompt = SYSTEM_PROMPT,
        maxIterations = 20,
    ) {
        installExtraFeatures()
    }
}
