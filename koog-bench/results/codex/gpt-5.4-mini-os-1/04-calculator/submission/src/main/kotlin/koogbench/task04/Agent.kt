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
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for basic arithmetic operations.")
public class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the sum as text.")
    fun plus(
        @LLMDescription("First addend.") a: Float,
        @LLMDescription("Second addend.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts the second number from the first and returns the difference as text.")
    fun minus(
        @LLMDescription("Minuend.") a: Float,
        @LLMDescription("Subtrahend.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers and returns the product as text.")
    fun multiply(
        @LLMDescription("First factor.") a: Float,
        @LLMDescription("Second factor.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides the first number by the second and returns the quotient as text.")
    fun divide(
        @LLMDescription("Dividend.") a: Float,
        @LLMDescription("Divisor.") b: Float,
    ): String = if (b == 0f) "ERROR: Division by zero" else (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools())
    }

    val strategy = strategy<String, String>("calculator") {
        val callLLM by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallelTools = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo callLLM)
        edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
        edge((executeTools forwardTo sendToolResults))
        edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
        toolRegistry = toolRegistry,
        systemPrompt = "You are a calculator agent. Use the arithmetic tools for every calculation, including multi-step and parallel calculations. Answer concisely in natural language.",
        temperature = 0.0,
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}
