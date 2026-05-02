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

@LLMDescription("Tools for basic calculator operations")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers")
    fun plus(@LLMDescription("a") a: Float, @LLMDescription("b") b: Float): String = (a + b).toString()

    @Tool
    @LLMDescription("Subtracts second from first")
    fun minus(@LLMDescription("a") a: Float, @LLMDescription("b") b: Float): String = (a - b).toString()

    @Tool
    @LLMDescription("Multiplies two numbers")
    fun multiply(@LLMDescription("a") a: Float, @LLMDescription("b") b: Float): String = (a * b).toString()

    @Tool
    @LLMDescription("Divides first by second")
    fun divide(@LLMDescription("a") a: Float, @LLMDescription("b") b: Float): String = (a / b).toString()
}

private val calculatorStrategy = strategy<String, String>("calculator") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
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
        prompt = prompt("calc") {
            system(
                "You are a calculator. Always use the math tools for any arithmetic, " +
                    "including intermediate steps, and return the final answer based on tool results.",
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
