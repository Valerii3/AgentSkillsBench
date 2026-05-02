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
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Basic arithmetic tools")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers")
    fun plus(
        @LLMDescription("First addend") a: Float,
        @LLMDescription("Second addend") b: Float,
    ): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtract second number from first")
    fun minus(
        @LLMDescription("Minuend") a: Float,
        @LLMDescription("Subtrahend") b: Float,
    ): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiply two numbers")
    fun multiply(
        @LLMDescription("First factor") a: Float,
        @LLMDescription("Second factor") b: Float,
    ): String = (a * b).toString()

    @Tool
    @LLMDescription("Divide first number by second")
    fun divide(
        @LLMDescription("Dividend") a: Float,
        @LLMDescription("Divisor") b: Float,
    ): String = (a / b).toString()
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })

    edge(executeTools forwardTo sendResults)
    edge((sendResults forwardTo executeTools) onMultipleToolCalls { true })
    edge((sendResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(CalculatorTools().asTools()) }
    val cfg = AIAgentConfig(
        prompt = prompt("calculator") {
            system(
                "You are a calculator assistant. Always use the available tools for arithmetic and never do arithmetic directly in text.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = calculatorStrategy,
        agentConfig = cfg,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
