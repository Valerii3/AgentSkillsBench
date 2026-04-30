package koogbench.task00

import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertContains

class HelloAgentTest {

    @Test
    fun `smoke_test agent returns mocked LLM response`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMAnswer("hello, world").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("anything")
        assertContains(result, "hello")
    }
}
