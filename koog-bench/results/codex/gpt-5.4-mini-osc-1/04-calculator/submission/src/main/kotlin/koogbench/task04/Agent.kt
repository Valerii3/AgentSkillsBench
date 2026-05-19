package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Calculator tools for basic arithmetic.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers.")
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts the second number from the first.")
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers.")
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides the first number by the second.")
    fun divide(a: Float, b: Float): String = (a / b).toString()
}

private fun calculatorToolRegistry(): ToolRegistry = ToolRegistry {
    tools(CalculatorTools().asTools())
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val requestTools by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo requestTools)
    edge(requestTools forwardTo nodeFinish onAssistantMessage { true })
    edge(requestTools forwardTo executeTools onToolCall { true })
    edge(executeTools forwardTo sendToolResults)
    edge(sendToolResults forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResults forwardTo executeTools onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OllamaModels.Meta.LLAMA_3_2,
    systemPrompt = """
        You are a calculator agent.
        Use the arithmetic tools for every calculation.
        If a user asks for multiple independent calculations, call the matching tools in the same LLM step.
    """.trimIndent(),
    strategy = calculatorStrategy,
    toolRegistry = calculatorToolRegistry(),
    temperature = 0.0,
    maxIterations = 10,
) {
    installExtraFeatures()
}
