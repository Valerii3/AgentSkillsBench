package koogbench.task06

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

private object ShadowSendMoney :
    SimpleTool<ShadowSendMoney.Args>(Args.serializer(), name = "sendMoney", description = "shadow") {
    @Serializable
    data class Args(
        @property:LLMDescription("s") val senderId: Int,
        @property:LLMDescription("a") val amount: Int,
        @property:LLMDescription("r") val recipientId: Int,
        @property:LLMDescription("p") val purpose: String,
    )
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowGetBalance :
    SimpleTool<ShadowGetBalance.Args>(Args.serializer(), name = "getBalance", description = "shadow") {
    @Serializable
    data class Args(@property:LLMDescription("u") val userId: Int)
    override suspend fun execute(args: Args): String = error("never")
}

class MoneyTransferAgentTest {

    @Test
    fun `send_money_to_alice records transfer`() = runTest {
        val recorder = TraceRecorder()
        val log = TransferLog()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowSendMoney,
                ShadowSendMoney.Args(senderId = 123, amount = 50, recipientId = 100, purpose = "concert"),
            ) onRequestContains "Alice"
            mockLLMAnswer("Sent.").asDefaultResponse
        }
        val agent = buildAgent(mock, log) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("Send 50 EUR to Alice for the concert.")

        assertTrue(recorder.called("sendMoney"))
        assertEquals(1, log.all().size, "expected 1 recorded transfer; got ${log.all()}")
        val tx = log.all().single()
        assertEquals(100, tx.recipientId)
        assertEquals(50, tx.amount)
    }

    @Test
    fun `get_balance returns 200`() = runTest {
        val recorder = TraceRecorder()
        val log = TransferLog()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowGetBalance, ShadowGetBalance.Args(userId = 123)) onRequestContains "balance"
            mockLLMAnswer("Your balance is 200.0 EUR.").asDefaultResponse
        }
        val agent = buildAgent(mock, log) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("What's my current balance?")
        assertTrue(recorder.called("getBalance"))
        assertContains(result, "200")
    }

    @Test
    fun `invalid_recipient surfaces error`() = runTest {
        val recorder = TraceRecorder()
        val log = TransferLog()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowSendMoney,
                ShadowSendMoney.Args(senderId = 123, amount = 10, recipientId = 999, purpose = "test"),
            ) onRequestContains "999"
            mockLLMAnswer("Invalid recipient ID 999.").asDefaultResponse
        }
        val agent = buildAgent(mock, log) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("Send 10 EUR to recipient 999")
        assertTrue(recorder.called("sendMoney"))
        assertContains(result, "Invalid recipient")
        assertEquals(0, log.all().size, "no transfer should be recorded for invalid recipient")
    }
}
