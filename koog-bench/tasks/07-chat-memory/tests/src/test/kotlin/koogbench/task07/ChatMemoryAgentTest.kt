package koogbench.task07

import ai.koog.agents.chatMemory.feature.InMemoryChatHistoryProvider
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.prompt.message.Message
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertTrue

class ChatMemoryAgentTest {

    @Test
    fun `first_run_persists user message under session id`() = runTest {
        val recorder = TraceRecorder()
        val provider = InMemoryChatHistoryProvider()
        val mock = getMockExecutor { mockLLMAnswer("Got it.").asDefaultResponse }
        val agent = buildAgent(mock, provider) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("My favorite color is blue.", "s1")
        val history = provider.load("s1")
        assertTrue(
            history.any { it is Message.User && it.content.contains("blue") },
            "expected user message about blue in s1; got $history",
        )
    }

    @Test
    fun `second_run sees history from first turn`() = runTest {
        val provider = InMemoryChatHistoryProvider()
        val mock = getMockExecutor { mockLLMAnswer("Sure thing.").asDefaultResponse }
        val agent = buildAgent(mock, provider)
        agent.run("My favorite color is blue.", "s1")
        agent.run("What's my favorite color?", "s1")
        val history = provider.load("s1")
        val userMsgs = history.filterIsInstance<Message.User>()
        assertTrue(userMsgs.size >= 2, "expected ≥2 user messages in history; got ${userMsgs.size}")
        assertTrue(userMsgs.any { it.content.contains("blue") }, "history should still include first turn")
        assertTrue(userMsgs.any { it.content.contains("favorite color") }, "history should include second turn")
    }

    @Test
    fun `isolated_session does not leak between session ids`() = runTest {
        val provider = InMemoryChatHistoryProvider()
        val mock = getMockExecutor { mockLLMAnswer("OK.").asDefaultResponse }
        val agent = buildAgent(mock, provider)
        agent.run("Secret password is rosebud.", "s1")
        val s2 = provider.load("s2")
        assertTrue(s2.none { it is Message.User && it.content.contains("rosebud") }, "s2 must not see s1's messages")
    }
}
