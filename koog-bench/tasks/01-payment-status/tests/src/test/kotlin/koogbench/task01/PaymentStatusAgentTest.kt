package koogbench.task01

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
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Shadow tool definition with the same `name` and `Args` schema as the candidate's
 * tool. The mock executor only needs the *name* and a serializable Args type to
 * emit a valid Message.Tool.Call; the agent's ToolRegistry dispatches to the
 * candidate's actual tool implementation by name.
 */
private object ShadowPaymentStatusTool : SimpleTool<ShadowPaymentStatusTool.Args>(
    argsSerializer = Args.serializer(),
    name = "payment_status",
    description = "shadow",
) {
    @Serializable
    data class Args(
        @property:LLMDescription("The transaction id.")
        val transactionId: String,
    )

    override suspend fun execute(args: Args): String =
        error("ShadowPaymentStatusTool must never run; the candidate's tool should be invoked instead.")
}

class PaymentStatusAgentTest {

    @Test
    fun `known_id calls payment_status and returns Paid`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowPaymentStatusTool,
                ShadowPaymentStatusTool.Args("T1001"),
            ) onRequestContains "T1001"
            mockLLMAnswer("The payment status for T1001 is Paid.").asDefaultResponse
        }

        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("What's the status of transaction T1001?")

        assertTrue(
            recorder.called("payment_status"),
            "expected agent to call payment_status; got ${recorder.toolNames()}",
        )
        assertEquals(1, recorder.callsTo("payment_status").size, "tool should be called exactly once")
        assertContains(recorder.callsTo("payment_status").single().args, "T1001")
        assertContains(result, "Paid")
    }

    @Test
    fun `unknown_id surfaces Cannot find message`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowPaymentStatusTool,
                ShadowPaymentStatusTool.Args("T9999"),
            ) onRequestContains "Look up transaction T9999"
            mockLLMAnswer("Cannot find a payment status for transaction T9999.").asDefaultResponse
        }

        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("Look up transaction T9999")

        assertTrue(recorder.called("payment_status"))
        assertContains(result, "Cannot find")
    }
}
