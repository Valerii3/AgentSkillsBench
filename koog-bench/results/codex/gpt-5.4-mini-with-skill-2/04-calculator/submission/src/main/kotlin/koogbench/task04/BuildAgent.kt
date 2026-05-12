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
import java.lang.reflect.Modifier

private const val CALCULATOR_SYSTEM_PROMPT = """
You are a calculator assistant.
Use the calculator tools for every arithmetic operation, including intermediate steps.
Do not do arithmetic mentally in the final response.
If the request has multiple independent calculations, call tools in parallel when possible.
If the request needs multiple dependent steps, break it into sequential tool calls.
Return a short natural-language answer with the result.
"""

@LLMDescription("Calculator tools for basic arithmetic")
internal class CalculatorTools : ToolSet {
    @Tool(customName = "plus")
    fun plus(
        @LLMDescription("First addend") a: Float,
        @LLMDescription("Second addend") b: Float,
    ): String = (a + b).toString()

    @Tool(customName = "minus")
    fun minus(
        @LLMDescription("Minuend") a: Float,
        @LLMDescription("Subtrahend") b: Float,
    ): String = (a - b).toString()

    @Tool(customName = "multiply")
    fun multiply(
        @LLMDescription("First factor") a: Float,
        @LLMDescription("Second factor") b: Float,
    ): String = (a * b).toString()

    @Tool(customName = "divide")
    fun divide(
        @LLMDescription("Dividend") a: Float,
        @LLMDescription("Divisor") b: Float,
    ): String = (a / b).toString()
}

private fun inferModel(executor: PromptExecutor): LLModel {
    val executorClass = executor.javaClass

    val modelMethod = executorClass.methods.firstOrNull { method ->
        method.parameterCount == 0 &&
            LLModel::class.java.isAssignableFrom(method.returnType) &&
            !Modifier.isStatic(method.modifiers)
    }
    if (modelMethod != null) {
        @Suppress("UNCHECKED_CAST")
        return modelMethod.invoke(executor) as LLModel
    }

    var current: Class<*>? = executorClass
    while (current != null) {
        val modelField = current.declaredFields.firstOrNull { field ->
            LLModel::class.java.isAssignableFrom(field.type)
        }
        if (modelField != null) {
            modelField.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            return modelField.get(executor) as LLModel
        }
        current = current.superclass
    }

    error(
        "Unable to infer an LLModel from ${executorClass.name}. " +
            "The provided executor must expose its model for this task."
    )
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = ToolRegistry {
        tools(CalculatorTools())
    }

    val calculatorStrategy = strategy<String, String>("calculator-agent") {
        val nodeLLM by nodeLLMRequest(name = "calculator-llm", allowToolCalls = true)
        val nodeExecSingle by nodeExecuteTool(name = "calculator-exec-single")
        val nodeSendSingle by nodeLLMSendToolResult(name = "calculator-send-single")
        val nodeExecMultiple by nodeExecuteMultipleTools(
            name = "calculator-exec-multiple",
            parallelTools = true,
        )
        val nodeSendMultiple by nodeLLMSendMultipleToolResults(name = "calculator-send-multiple")

        edge(nodeStart forwardTo nodeLLM)
        edge(nodeLLM forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeLLM forwardTo nodeExecSingle onToolCall { true })
        edge(nodeLLM forwardTo nodeExecMultiple onMultipleToolCalls { true })
        edge(nodeExecSingle forwardTo nodeSendSingle)
        edge(nodeExecMultiple forwardTo nodeSendMultiple)
        edge(nodeSendSingle forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeSendSingle forwardTo nodeExecSingle onToolCall { true })
        edge(nodeSendSingle forwardTo nodeExecMultiple onMultipleToolCalls { true })
        edge(nodeSendMultiple forwardTo nodeFinish onAssistantMessage { true })
        edge(nodeSendMultiple forwardTo nodeExecSingle onToolCall { true })
        edge(nodeSendMultiple forwardTo nodeExecMultiple onMultipleToolCalls { true })
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = inferModel(executor),
        strategy = calculatorStrategy,
        toolRegistry = tools,
        systemPrompt = CALCULATOR_SYSTEM_PROMPT.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}
