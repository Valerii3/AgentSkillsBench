package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap

private const val CALCULATOR_SYSTEM_PROMPT = """
You are a calculator agent.
Use the calculator tools for every arithmetic operation.
Never do arithmetic directly in the final answer.
If a request needs multiple independent calculations, call multiple tools in the same turn.
If a request needs several dependent steps, chain tool calls until the result is complete.
Respond in natural language after the arithmetic is finished.
"""

@LLMDescription("Calculator tools for basic arithmetic")
class CalculatorTools : ToolSet {
    @Tool
    @LLMDescription("Add two numbers.")
    fun plus(
        @LLMDescription("First addend") a: Float,
        @LLMDescription("Second addend") b: Float,
    ): String = "${a + b}"

    @Tool
    @LLMDescription("Subtract two numbers.")
    fun minus(
        @LLMDescription("Number being subtracted from") a: Float,
        @LLMDescription("Number to subtract") b: Float,
    ): String = "${a - b}"

    @Tool
    @LLMDescription("Multiply two numbers.")
    fun multiply(
        @LLMDescription("First factor") a: Float,
        @LLMDescription("Second factor") b: Float,
    ): String = "${a * b}"

    @Tool
    @LLMDescription("Divide two numbers.")
    fun divide(
        @LLMDescription("Dividend") a: Float,
        @LLMDescription("Divisor") b: Float,
    ): String = "${a / b}"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = resolveModel(executor)
    val tools = ToolRegistry {
        tools(CalculatorTools())
    }

    val calculatorStrategy = strategy<String, String>("calculator-agent") {
        val nodeLLM by nodeLLMRequest(name = "request", allowToolCalls = true)
        val nodeExecTool by nodeExecuteTool(name = "execOne")
        val nodeSendToolResult by nodeLLMSendToolResult(name = "sendOne")
        val nodeExecMultipleTools by nodeExecuteMultipleTools(
            name = "execMany",
            parallel = true,
        )
        val nodeSendMultipleToolResults by nodeLLMSendMultipleToolResults(name = "sendMany")

        edge(nodeStart forwardTo nodeLLM)
        edge(nodeLLM forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeLLM forwardTo nodeExecTool onToolCall { true })
        edge(nodeLLM forwardTo nodeExecMultipleTools onMultipleToolCalls { true })

        edge(nodeExecTool forwardTo nodeSendToolResult)
        edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeSendToolResult forwardTo nodeExecTool onToolCall { true })
        edge(nodeSendToolResult forwardTo nodeExecMultipleTools onMultipleToolCalls { true })

        edge(nodeExecMultipleTools forwardTo nodeSendMultipleToolResults)
        edge(nodeSendMultipleToolResults forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeSendMultipleToolResults forwardTo nodeExecTool onToolCall { true })
        edge(nodeSendMultipleToolResults forwardTo nodeExecMultipleTools onMultipleToolCalls { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = calculatorStrategy,
        toolRegistry = tools,
        systemPrompt = CALCULATOR_SYSTEM_PROMPT,
        temperature = 0.0,
        maxIterations = 16,
        installFeatures = installExtraFeatures,
    )
}

private fun resolveModel(executor: PromptExecutor): LLModel {
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())
    val queue: ArrayDeque<Any> = ArrayDeque()
    queue.add(executor)

    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (!visited.add(current)) continue

        if (current is LLModel) {
            return current
        }

        for (method in current.javaClass.methods) {
            if (method.parameterCount != 0) continue
            if (!LLModel::class.java.isAssignableFrom(method.returnType)) continue

            method.isAccessible = true
            val value = runCatching { method.invoke(current) }.getOrNull()
            if (value is LLModel) {
                return value
            }
        }

        for (field in current.javaClass.declaredFields) {
            if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue

            field.isAccessible = true
            val value = runCatching { field.get(current) }.getOrNull() ?: continue
            if (value is LLModel) {
                return value
            }
            if (shouldTraverse(value)) {
                queue.add(value)
            }
        }
    }

    error(
        "Unable to resolve an LLModel from the provided PromptExecutor. " +
            "The calculator agent needs the executor's bound model to construct the Koog agent.",
    )
}

private fun shouldTraverse(value: Any): Boolean {
    val className = value.javaClass.name
    if (className.startsWith("java.")) return false
    if (className.startsWith("kotlin.")) return false
    if (value is CharSequence || value is Number || value is Boolean || value is Enum<*>) return false
    if (value is Collection<*>) return false
    if (value is Map<*, *>) return false
    return true
}
