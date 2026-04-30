package koogbench

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.features.eventHandler.feature.EventHandlerConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

/**
 * Records every tool call and final agent result observed during a test run.
 * Use [eventHandlerConfig] to wire it into an [AIAgent] under test.
 */
class TraceRecorder {
    val toolCalls: MutableList<ToolCall> = mutableListOf()
    val errors: MutableList<Throwable> = mutableListOf()
    var lastResult: Any? = null
        private set

    data class ToolCall(val name: String, val args: String)

    val eventHandlerConfig: EventHandlerConfig.() -> Unit = {
        onToolCallStarting { ctx ->
            toolCalls += ToolCall(ctx.toolName, ctx.toolArgs.toString())
        }
        onAgentExecutionFailed { ctx -> errors += ctx.throwable }
        onAgentCompleted { ctx -> lastResult = ctx.result }
    }

    fun toolNames(): List<String> = toolCalls.map { it.name }

    fun called(toolName: String): Boolean = toolCalls.any { it.name == toolName }

    fun callsTo(toolName: String): List<ToolCall> = toolCalls.filter { it.name == toolName }
}

/**
 * Sensible default agent config when a candidate doesn't supply its own.
 * The model is a relaxed mock — we never hit a real LLM.
 */
fun benchAgentConfig(systemPrompt: String, maxIterations: Int = 20): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("bench-test") { system(systemPrompt) },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = maxIterations,
    )

/**
 * Minimal agent config using a real LLModel ID — useful when the candidate
 * graph references model APIs that don't tolerate a relaxed mockk model.
 */
fun benchAgentConfigWithRealModel(systemPrompt: String, maxIterations: Int = 20): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("bench-test") { system(systemPrompt) },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = maxIterations,
    )

/**
 * Convenience for installing the test feature + event handler in one go.
 */
fun AIAgent<*, *>.installBenchObservers(recorder: TraceRecorder) {
    // No-op: the agent must be built with these features installed already.
    // This function exists as a documentation anchor; tests should pass the
    // recorder.eventHandlerConfig directly to the agent builder.
    require(recorder.toolCalls.isEmpty() || recorder.toolCalls.isNotEmpty())
}
