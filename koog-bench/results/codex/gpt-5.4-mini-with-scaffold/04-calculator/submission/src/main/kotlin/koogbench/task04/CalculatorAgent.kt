package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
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
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.params.LLMParams

@LLMDescription("Calculator tools for basic arithmetic")
class CalculatorTools : ToolSet {
    @Tool("plus")
    @LLMDescription("Add two numbers")
    fun plus(
        @LLMDescription("First addend")
        a: Float,
        @LLMDescription("Second addend")
        b: Float,
    ): String = (a + b).toString()

    @Tool("minus")
    @LLMDescription("Subtract the second number from the first")
    fun minus(
        @LLMDescription("Minuend")
        a: Float,
        @LLMDescription("Subtrahend")
        b: Float,
    ): String = (a - b).toString()

    @Tool("multiply")
    @LLMDescription("Multiply two numbers")
    fun multiply(
        @LLMDescription("First factor")
        a: Float,
        @LLMDescription("Second factor")
        b: Float,
    ): String = (a * b).toString()

    @Tool("divide")
    @LLMDescription("Divide the first number by the second")
    fun divide(
        @LLMDescription("Dividend")
        a: Float,
        @LLMDescription("Divisor")
        b: Float,
    ): String = (a / b).toString()
}

private fun calculatorToolRegistry(): ToolRegistry = ToolRegistry {
    tools(CalculatorTools().asTools())
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val nodeCallLLM by nodeLLMRequestMultiple()
    val nodeExecuteToolMultiple by nodeExecuteMultipleTools(parallelTools = true)
    val nodeSendToolResultMultiple by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo nodeCallLLM)

    edge(
        (nodeCallLLM forwardTo nodeFinish)
            .transformed { it.first() }
            .onAssistantMessage { true }
    )

    edge(
        (nodeCallLLM forwardTo nodeExecuteToolMultiple)
            .onMultipleToolCalls { true }
    )

    edge(nodeExecuteToolMultiple forwardTo nodeSendToolResultMultiple)

    edge(
        (nodeSendToolResultMultiple forwardTo nodeExecuteToolMultiple)
            .onMultipleToolCalls { true }
    )

    edge(
        (nodeSendToolResultMultiple forwardTo nodeFinish)
            .transformed { it.first() }
            .onAssistantMessage { true }
    )
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: ai.koog.agents.core.agent.GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("calculator", params = LLMParams(temperature = 0.0)) {
            system(
                """
                You solve arithmetic questions using the provided calculator tools.
                Always use tools for arithmetic instead of doing math directly in the final answer.
                If a question has multiple independent calculations, request them together when possible.
                If one step depends on another, use the tool results to decide the next call.
                Return a short natural-language answer after the tools finish.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4o,
        maxAgentIterations = 50,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = agentConfig,
        toolRegistry = calculatorToolRegistry(),
    ) {
        installExtraFeatures()
    }
}
