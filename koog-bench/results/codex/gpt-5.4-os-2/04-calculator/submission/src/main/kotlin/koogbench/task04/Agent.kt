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
import ai.koog.agents.core.dsl.extension.transformed
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Arithmetic tools for a calculator agent.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("The first addend.")
        a: Float,
        @LLMDescription("The second addend.")
        b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract the second number from the first number.")
    fun minus(
        @LLMDescription("The number to subtract from.")
        a: Float,
        @LLMDescription("The number to subtract.")
        b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("The first factor.")
        a: Float,
        @LLMDescription("The second factor.")
        b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide the first number by the second number.")
    fun divide(
        @LLMDescription("The dividend.")
        a: Float,
        @LLMDescription("The divisor.")
        b: Float,
    ): String = (a / b).toString()
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendToolResults)
    edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
    edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools().asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a calculator agent.
            Never do arithmetic in plain text without using tools.
            Use the provided calculator tools for every arithmetic operation.
            When independent calculations can be done separately, issue all relevant tool calls in the same step.
            For chained expressions, use earlier tool results in later tool calls.
            After all tool calls are complete, answer concisely with the computed result or results.
        """.trimIndent(),
        strategy = calculatorStrategy,
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 20,
    ) {
        installExtraFeatures()
    }
}
