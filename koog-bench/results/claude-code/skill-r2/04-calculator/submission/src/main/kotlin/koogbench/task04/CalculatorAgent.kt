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
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Calculator tools for arithmetic operations")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers")
    fun plus(
        @LLMDescription("First number") a: Float,
        @LLMDescription("Second number") b: Float
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract two numbers (a - b)")
    fun minus(
        @LLMDescription("First number") a: Float,
        @LLMDescription("Second number") b: Float
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers")
    fun multiply(
        @LLMDescription("First number") a: Float,
        @LLMDescription("Second number") b: Float
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide two numbers (a / b)")
    fun divide(
        @LLMDescription("Numerator") a: Float,
        @LLMDescription("Denominator") b: Float
    ): String {
        return if (b == 0f) "Error: Division by zero" else (a / b).toString()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a helpful calculator assistant. When asked a math question:
        1. Identify which arithmetic operations you need to perform
        2. Use the available tools (plus, minus, multiply, divide) to calculate
        3. For multiple operations, call tools in sequence if they depend on each other
        4. For independent operations, call multiple tools in a single request
        5. Return a natural language answer based on the calculations
    """.trimIndent()

    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    val agent = AIAgent(
        promptExecutor = executor,
        llmModel = executor.model,
        strategy = singleRunStrategy(ToolCalls.PARALLEL),
        toolRegistry = toolRegistry,
        systemPrompt = systemPrompt,
        maxIterations = 20,
        installFeatures = installExtraFeatures
    )

    return agent
}
