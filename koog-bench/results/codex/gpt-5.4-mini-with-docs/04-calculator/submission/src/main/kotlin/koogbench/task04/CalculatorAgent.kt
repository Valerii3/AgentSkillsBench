package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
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
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("A small calculator tool set for arithmetic questions.")
object CalculatorTools : ToolSet {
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
    ): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val calculatorStrategy = strategy<String, String>("calculator-agent") {
        val requestLLM by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallelTools = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo requestLLM)
        edge((requestLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((requestLLM forwardTo executeTools) onMultipleToolCalls { true })
        edge(executeTools forwardTo sendToolResults)
        edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
    }

    val toolRegistry = ToolRegistry {
        tools(CalculatorTools)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("calculator-agent") {
            system(
                "You are a calculator assistant. Use the provided arithmetic tools for every calculation, " +
                    "including intermediate steps. Return a natural language answer after the tools finish."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
