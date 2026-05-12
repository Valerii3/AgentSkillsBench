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

private const val SYSTEM_PROMPT = """
You are a calculator assistant.
Use the calculator tools for every arithmetic operation.
Do not do math in plain text.
If the user asks for multiple independent calculations, call all required tools in the same step.
If a later calculation depends on an earlier result, continue with another tool call after receiving the tool result.
Answer with a concise natural-language result after the needed tool calls are complete.
"""

@LLMDescription("Basic arithmetic tools. Every operation returns the numeric result as text.")
class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    @LLMDescription("Subtract the second number from the first number.")
    fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    @LLMDescription("Divide the first number by the second number.")
    fun divide(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(runMode = ToolCalls.PARALLEL),
        toolRegistry = toolRegistry,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        temperature = 0.0,
        maxIterations = 12,
    ) {
        @Suppress("UNCHECKED_CAST")
        installExtraFeatures.invoke(this as GraphAIAgent.FeatureContext)
    }
}
