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

@LLMDescription("Arithmetic tools for addition, subtraction, multiplication, and division.")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the result as text.")
    fun plus(
        @LLMDescription("The first addend.")
        a: Float,
        @LLMDescription("The second addend.")
        b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts the second number from the first and returns the result as text.")
    fun minus(
        @LLMDescription("The minuend.")
        a: Float,
        @LLMDescription("The subtrahend.")
        b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers and returns the result as text.")
    fun multiply(
        @LLMDescription("The first factor.")
        a: Float,
        @LLMDescription("The second factor.")
        b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides the first number by the second and returns the result as text.")
    fun divide(
        @LLMDescription("The dividend.")
        a: Float,
        @LLMDescription("The divisor.")
        b: Float,
    ): String = (a / b).toString()
}

private object CalculatorStrategy {
    val graph = strategy<String, String>("calculator") {
        val callLlm by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallelTools = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo callLlm)
        edge((callLlm forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((callLlm forwardTo executeTools) onMultipleToolCalls { true })
        edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
        edge(executeTools forwardTo sendToolResults)
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(CalculatorTools().asTools())
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(
                "You are a calculator. Always solve arithmetic by calling the provided tools. " +
                    "Use multiple independent tool calls in parallel when possible. " +
                    "Do not do arithmetic in plain text without tools.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = CalculatorStrategy.graph,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
