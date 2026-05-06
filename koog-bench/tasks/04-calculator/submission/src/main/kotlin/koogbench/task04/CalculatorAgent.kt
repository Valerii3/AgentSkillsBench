package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

@LLMDescription("Calculator tools for basic arithmetic")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the sum as text.")
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts the second number from the first and returns the difference as text.")
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers and returns the product as text.")
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides the first number by the second and returns the quotient as text.")
    fun divide(a: Float, b: Float): String = (a / b).toString()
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
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = singleRunStrategy(runMode = ToolCalls.PARALLEL),
        systemPrompt = """
            You are a calculator assistant.
            Solve arithmetic questions only by using the provided tools.
            Use tools for every arithmetic step, including intermediate results.
            If multiple calculations are independent, request them in parallel.
            Return a concise natural-language answer.
        """.trimIndent(),
        temperature = 0.0,
        toolRegistry = toolRegistry,
        maxIterations = 50,
        installFeatures = installExtraFeatures,
    )
}
