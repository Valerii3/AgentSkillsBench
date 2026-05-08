package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.strategy.GoalOrientedActionPlanner
import ai.koog.prompt.executor.model.PromptExecutor

class CalculatorTools {
    fun plus(a: Float, b: Float): String = (a + b).toString()
    fun minus(a: Float, b: Float): String = (a - b).toString()
    fun multiply(a: Float, b: Float): String = (a * b).toString()
    fun divide(a: Float, b: Float): String =
        if (b == 0f) "Error: Division by zero" else (a / b).toString()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = CalculatorTools()

    return GraphAIAgent.build<String, String>(executor) {
        installExtraFeatures()

        tools(tools)

        strategy = GoalOrientedActionPlanner(
            systemPrompt = """You are a helpful calculator assistant.
When the user asks an arithmetic question, use the available calculator tools to perform calculations.
Provide a clear natural language answer based on the tool results.
You can call multiple tools in one step for parallel execution."""
        )
    }
}
