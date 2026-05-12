package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

private fun formatResult(value: Float): String = value.toString()

@Suppress("unused")
fun plus(a: Float, b: Float): String = formatResult(a + b)

@Suppress("unused")
fun minus(a: Float, b: Float): String = formatResult(a - b)

@Suppress("unused")
fun multiply(a: Float, b: Float): String = formatResult(a * b)

@Suppress("unused")
fun divide(a: Float, b: Float): String = formatResult(a / b)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent(executor) {
        installExtraFeatures()

        systemPrompt(
            """
            You are a calculator agent.
            Solve arithmetic questions only by using the available tools.
            If a question has multiple independent calculations, call tools in parallel when possible.
            If a question needs intermediate values, use sequential tool calls.
            Return a concise natural-language answer.
            """.trimIndent()
        )

        tool(::plus)
        tool(::minus)
        tool(::multiply)
        tool(::divide)
    }
}
