package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val calculatorToolRegistry = ToolRegistry {
    tools(CalculatorTools())
}

private const val CALCULATOR_SYSTEM_PROMPT = """
You are a calculator assistant.
Use the provided calculator tools for every arithmetic operation.
If the user asks for multiple independent calculations, call all needed tools together.
If a later step depends on an earlier result, wait for the tool result and then call the next tool.
When the tools are finished, answer naturally and include the final numeric results.
Do not perform arithmetic in the final response without using tools first.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(ToolCalls.PARALLEL),
        toolRegistry = calculatorToolRegistry,
        systemPrompt = CALCULATOR_SYSTEM_PROMPT.trimIndent(),
        installFeatures = installExtraFeatures,
    )

@LLMDescription("Arithmetic calculator tools that always return numeric text results.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = formatResult(a + b)

    @Tool
    @LLMDescription("Subtract the second number from the first.")
    fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = formatResult(a - b)

    @Tool
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = formatResult(a * b)

    @Tool
    @LLMDescription("Divide the first number by the second.")
    fun divide(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = formatResult(a / b)
}

private fun formatResult(value: Float): String =
    if (value == 0f) "0.0" else value.toString()
