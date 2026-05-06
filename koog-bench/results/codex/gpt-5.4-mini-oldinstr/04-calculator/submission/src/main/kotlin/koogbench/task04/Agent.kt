package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.serialization.typeToken
import java.util.concurrent.Executors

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
    val tools = CalculatorTools().asTools()
    val toolRegistry = ToolRegistry(tools)
    val model = LLModel(LLMProvider.OpenAI, "gpt-4o-mini")
    val executorService = Executors.newCachedThreadPool { runnable ->
        Thread(runnable, "calculator-agent").apply {
            isDaemon = true
        }
    }
    val config = ai.koog.agents.core.agent.config.AIAgentConfig(
        prompt("calculator-agent") {
            system(
                "You are a calculator agent. Always use the provided arithmetic tools for calculations. " +
                    "If a request contains multiple independent calculations, call the relevant tools in the same turn when possible."
            )
        },
        model,
        20,
        executorService,
        executorService,
    )

    val graphStrategy = strategy("calculator-graph", ToolSelectionStrategy.ALL) {
        val request = nodeLLMRequestMultiple("request-calculation")
        val executeTools = nodeExecuteMultipleTools("execute-calculation-tools", true)
        val sendResults = nodeLLMSendMultipleToolResults("send-calculation-results")

        edge(nodeStart forwardTo request)
        edge((request forwardTo executeTools).onMultipleToolCalls { true })
        edge((request forwardTo nodeFinish).onAssistantMessage { true })
        edge(executeTools forwardTo sendResults)
        edge((sendResults forwardTo executeTools).onMultipleToolCalls { true })
        edge((sendResults forwardTo nodeFinish).onAssistantMessage { true })
    }

    return GraphAIAgent(
        typeToken<String>(),
        typeToken<String>(),
        executor,
        config,
        graphStrategy,
        toolRegistry,
        "calculator-agent",
        kotlin.time.Clock.System,
        installExtraFeatures,
    )
}
