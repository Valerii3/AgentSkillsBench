package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

private const val CALCULATOR_SYSTEM_PROMPT = """
You are a calculator agent.

Solve arithmetic questions by using the available tools.
For multi-step expressions, break them into tool calls.
If the user asks for multiple independent calculations, perform them independently.
Return a concise natural-language answer with the computed values.
"""

fun plus(a: Float, b: Float): String = (a + b).toString()

fun minus(a: Float, b: Float): String = (a - b).toString()

fun multiply(a: Float, b: Float): String = (a * b).toString()

fun divide(a: Float, b: Float): String = (a / b).toString()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("calculator-agent") {
            system(CALCULATOR_SYSTEM_PROMPT.trimIndent())
        },
    )

    return GraphAIAgent(
        executor = executor,
        config = config,
    ) {
        tool(::plus)
        tool(::minus)
        tool(::multiply)
        tool(::divide)
        installExtraFeatures()
    }
}
