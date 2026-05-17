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
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

private const val SYSTEM_PROMPT = """
You are a calculator agent.
Use the provided calculator tools for every arithmetic operation.
Never compute arithmetic directly in the final answer.
For multi-step problems, break the work into tool calls and reuse tool outputs.
If the user asks for multiple independent calculations, you may request multiple tool calls in the same step.
Return a concise natural-language answer that states the result or results clearly.
"""

@LLMDescription("Basic arithmetic tools for calculator tasks.")
private class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    @LLMDescription("Add two numbers and return the sum as text.")
    fun plus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    @LLMDescription("Subtract the second number from the first and return the difference as text.")
    fun minus(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    @LLMDescription("Multiply two numbers and return the product as text.")
    fun multiply(
        @LLMDescription("The first number.") a: Float,
        @LLMDescription("The second number.") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    @LLMDescription("Divide the first number by the second and return the quotient as text.")
    fun divide(
        @LLMDescription("The dividend.") a: Float,
        @LLMDescription("The divisor.") b: Float,
    ): String = (a / b).toString()
}

private val toolRegistry = ToolRegistry {
    tools(CalculatorTools())
}

private val calculatorStrategy = strategy<String, String>("task04-calculator") {
    val requestToolPlan by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendToolResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo requestToolPlan)
    edge((requestToolPlan forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((requestToolPlan forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendToolResults)
    edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = SYSTEM_PROMPT.trimIndent(),
            maxIterations = 32,
        ),
        toolRegistry = toolRegistry,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
