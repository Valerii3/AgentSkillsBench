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
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Calculator tools for basic arithmetic.")
private object CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the sum as text.")
    fun plus(
        @LLMDescription("First number.") a: Float,
        @LLMDescription("Second number.") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts the second number from the first and returns the difference as text.")
    fun minus(
        @LLMDescription("First number.") a: Float,
        @LLMDescription("Second number.") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers and returns the product as text.")
    fun multiply(
        @LLMDescription("First number.") a: Float,
        @LLMDescription("Second number.") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides the first number by the second and returns the quotient as text.")
    fun divide(
        @LLMDescription("First number.") a: Float,
        @LLMDescription("Second number.") b: Float,
    ): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools)
    }

    val strategy = strategy<String, String>("calculator-agent") {
        val requestTools by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallelTools = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo requestTools)
        edge(requestTools forwardTo nodeFinish onAssistantMessage { true })
        edge(requestTools forwardTo executeTools onMultipleToolCalls { true })
        edge(executeTools forwardTo sendToolResults)
        edge(sendToolResults forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToolResults forwardTo executeTools onMultipleToolCalls { true })
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = """
            You are a calculator agent.
            Use the provided arithmetic tools for every calculation.
            Do not do arithmetic directly in the final response.
            When a request has multiple independent operations, call the needed tools together.
            When a request has dependent steps, call tools in sequence.
            Respond naturally and clearly with the result.
        """.trimIndent(),
        strategy = strategy.build(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
