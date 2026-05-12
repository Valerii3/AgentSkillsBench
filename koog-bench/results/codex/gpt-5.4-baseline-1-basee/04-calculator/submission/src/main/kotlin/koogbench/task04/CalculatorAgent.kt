package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You are a calculator agent.

Always use the provided arithmetic tools for every calculation. Do not do
arithmetic directly in natural language.

Rules:
- Use `plus` for addition.
- Use `minus` for subtraction.
- Use `multiply` for multiplication.
- Use `divide` for division.
- When one result depends on a previous result, call tools sequentially.
- When the user asks for multiple independent calculations, call all
  independent tools in the same step.
- After all tool calls finish, answer in concise natural language.
"""

fun plus(a: Float, b: Float): String = (a + b).toString()

fun minus(a: Float, b: Float): String = (a - b).toString()

fun multiply(a: Float, b: Float): String = (a * b).toString()

fun divide(a: Float, b: Float): String = (a / b).toString()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        executor,
        prompt("task04-calculator") {
            system(SYSTEM_PROMPT.trimIndent())
        },
    ) {
        tool(::plus)
        tool(::minus)
        tool(::multiply)
        tool(::divide)
        installExtraFeatures()
    }
