package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.graph.nodeExecuteMultipleTools
import ai.koog.agents.core.agent.graph.nodeLLMRequestMultiple
import ai.koog.agents.core.agent.graph.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.registry.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor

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
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        register(CalculatorTools().asTools())
    }

    return GraphAIAgent.build(executor) {
        tools = toolRegistry
        graph {
            nodeLLMRequestMultiple()
            nodeExecuteMultipleTools(parallelTools = true)
            nodeLLMSendMultipleToolResults()
        }
        installExtraFeatures()
    }
}
