package koogbench.task10

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * Shadow tools matching the JSON schema produced by `createAgentTool` for
 * agents whose Input type is `String`.
 *
 * The agent-tool serializes its input as `AgentToolInput<String>`, which has
 * a single field `input: String`.
 */
private object ShadowTransferAgent :
    SimpleTool<ShadowTransferAgent.Args>(Args.serializer(), name = "transferMoney", description = "shadow") {
    @Serializable
    data class Args(@property:LLMDescription("input") val input: String = "")
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowAnalyticsAgent :
    SimpleTool<ShadowAnalyticsAgent.Args>(Args.serializer(), name = "analyzeTransactions", description = "shadow") {
    @Serializable
    data class Args(@property:LLMDescription("input") val input: String = "")
    override suspend fun execute(args: Args): String = error("never")
}

class RoutingAgentToolTest {

    @Test
    fun `route_to_transfer_agent_tool calls transferMoney`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowTransferAgent,
                ShadowTransferAgent.Args("Send 25 EUR to Daniel"),
            ) onRequestContains "Daniel"
            mockLLMAnswer("Transfer done.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("Send 25 EUR to Daniel")
        assertTrue(
            recorder.called("transferMoney"),
            "expected `transferMoney` agent-tool to be called; got ${recorder.toolNames()}",
        )
    }

    @Test
    fun `route_to_analytics_agent_tool calls analyzeTransactions`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowAnalyticsAgent,
                ShadowAnalyticsAgent.Args("How much did I spend on restaurants?"),
            ) onRequestContains "restaurants"
            mockLLMAnswer("Analytics done.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("How much did I spend on restaurants?")
        assertTrue(
            recorder.called("analyzeTransactions"),
            "expected `analyzeTransactions` agent-tool to be called; got ${recorder.toolNames()}",
        )
    }
}
