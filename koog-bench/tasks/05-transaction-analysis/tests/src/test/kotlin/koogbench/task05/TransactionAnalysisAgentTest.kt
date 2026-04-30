package koogbench.task05

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

private object ShadowGetTransactions :
    SimpleTool<ShadowGetTransactions.Args>(Args.serializer(), name = "getTransactions", description = "shadow") {
    @Serializable
    data class Args(
        @property:LLMDescription("u") val userId: String? = null,
        @property:LLMDescription("c") val category: String? = null,
        @property:LLMDescription("s") val startDate: String? = null,
        @property:LLMDescription("e") val endDate: String? = null,
    )
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowSumArray :
    SimpleTool<ShadowSumArray.Args>(Args.serializer(), name = "sumArray", description = "shadow") {
    @Serializable
    data class Args(@property:LLMDescription("comma") val numbers: String)
    override suspend fun execute(args: Args): String = error("never")
}

class TransactionAnalysisAgentTest {

    @Test
    fun `filter_by_category returns three Food and Dining items`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowGetTransactions,
                ShadowGetTransactions.Args(category = "Food & Dining"),
            ) onRequestContains "restaurants"
            mockLLMAnswer("You spent on Starbucks, Subway, Olive Garden.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("How much did I spend on restaurants?")
        assertTrue(recorder.called("getTransactions"))
        assertContains(result, "Starbucks")
        assertContains(result, "Subway")
        assertContains(result, "Olive Garden")
    }

    @Test
    fun `sum_array returns 107 point 98`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowSumArray,
                ShadowSumArray.Args(numbers = "5.99, 12.49, 89.50"),
            ) onRequestContains "total"
            mockLLMAnswer("The total is 107.98.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("Compute total of 5.99, 12.49, 89.50")
        assertTrue(recorder.called("sumArray"))
        assertContains(result, "107.98")
    }

    @Test
    fun `unknown_category returns Invalid category`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowGetTransactions,
                ShadowGetTransactions.Args(category = "Bogus"),
            ) onRequestContains "Bogus"
            mockLLMAnswer("Invalid category Bogus.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("Spending on Bogus category")
        assertTrue(recorder.called("getTransactions"))
        assertContains(result, "Invalid category")
    }
}
