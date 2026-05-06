@file:OptIn(kotlin.ExperimentalStdlibApi::class)

package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.dsl.builder.AIAgentGraphStrategyBuilder
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.dsl.extension.transformed
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import kotlin.reflect.typeOf

class CalculatorTools : ToolSet {
    @Tool
    fun plus(a: Float, b: Float): String = (a + b).toString()

    @Tool
    fun minus(a: Float, b: Float): String = (a - b).toString()

    @Tool
    fun multiply(a: Float, b: Float): String = (a * b).toString()

    @Tool
    fun divide(a: Float, b: Float): String = (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val calculatorTools = CalculatorTools().asTools()
    val toolRegistry = ToolRegistry {
        calculatorTools.forEach { tool(it) }
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("calculator") {
            system("You are a calculator. Use the provided tools for every arithmetic operation. When multiple independent calculations are needed, request them in the same assistant response.")
        },
        model = OpenAIModels.CostOptimized.GPT4oMini,
        maxAgentIterations = 50,
    )

    val strategy = AIAgentGraphStrategyBuilder(
        name = "calculator",
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        toolSelectionStrategy = ToolSelectionStrategy.ALL,
    ).apply {
        val callLLM by nodeLLMRequestMultiple()
        val executeTools by nodeExecuteMultipleTools(parallelTools = true)
        val sendToolResults by nodeLLMSendMultipleToolResults()

        edge(nodeStart forwardTo callLLM)
        edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
        edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
        edge(executeTools forwardTo sendToolResults)
        edge((sendToolResults forwardTo executeTools) onMultipleToolCalls { true })
        edge((sendToolResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    }.build()

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
