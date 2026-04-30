package koogbench.task09

import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import ai.koog.agents.features.eventHandler.feature.EventHandler
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains

class RoutingGraphAgentTest {

    private val transferJson = """
        {"type":"ClassifiedBankRequest","requestType":"Transfer","userRequest":"Send 25 EUR to Daniel"}
    """.trimIndent()

    private val analyticsJson = """
        {"type":"ClassifiedBankRequest","requestType":"Analytics","userRequest":"How much did I spend on restaurants?"}
    """.trimIndent()

    @Test
    fun `route_transfer ends in transfer branch`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMAnswer(transferJson) onRequestContains "Daniel"
            mockLLMAnswer(transferJson).asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("Send 25 EUR to Daniel")
        assertContains(result, "Transfer", message = "expected transfer-branch result; got $result")
    }

    @Test
    fun `route_analytics ends in analytics branch`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMAnswer(analyticsJson) onRequestContains "restaurants"
            mockLLMAnswer(analyticsJson).asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("How much did I spend on restaurants?")
        assertContains(result, "Analytics", message = "expected analytics-branch result; got $result")
    }
}
