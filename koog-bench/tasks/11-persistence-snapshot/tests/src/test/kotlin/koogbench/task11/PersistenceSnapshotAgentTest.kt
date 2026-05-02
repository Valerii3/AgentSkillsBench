package koogbench.task11

import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.snapshot.feature.isTombstone
import ai.koog.agents.snapshot.providers.InMemoryPersistenceStorageProvider
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class PersistenceSnapshotAgentTest {

    @Test
    fun `creates_checkpoints and tombstone for completed run`() = runTest {
        val storage = InMemoryPersistenceStorageProvider()
        val recorder = TraceRecorder()
        val agent = buildAgent(getMockExecutor { }, storage) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("alpha request", sessionId = "session-alpha")

        assertTrue(result.contains("alpha request"), "result should include the input; got $result")
        eventually("expected persisted checkpoints for session-alpha") {
            storage.getCheckpoints("session-alpha").isNotEmpty()
        }
        eventually("expected latest checkpoint to be a tombstone after completion") {
            storage.getLatestCheckpoint("session-alpha")?.isTombstone() == true
        }
        assertTrue(recorder.errors.isEmpty(), "agent errors: ${recorder.errors}")
        assertNotNull(recorder.lastResult, "EventHandler should observe completion")
    }

    @Test
    fun `session_isolation keeps checkpoint streams separate`() = runTest {
        val storage = InMemoryPersistenceStorageProvider()
        val agent = buildAgent(getMockExecutor { }, storage)

        agent.run("first request", sessionId = "session-one")
        agent.run("second request", sessionId = "session-two")

        eventually("expected checkpoints for session-one") {
            storage.getCheckpoints("session-one").isNotEmpty()
        }
        eventually("expected checkpoints for session-two") {
            storage.getCheckpoints("session-two").isNotEmpty()
        }

        val firstLatest = storage.getLatestCheckpoint("session-one")
        val secondLatest = storage.getLatestCheckpoint("session-two")
        assertNotNull(firstLatest, "session-one latest checkpoint")
        assertNotNull(secondLatest, "session-two latest checkpoint")
        assertTrue(firstLatest.checkpointId != secondLatest.checkpointId, "sessions should not share checkpoint ids")
        assertTrue(storage.getCheckpoints("missing-session").isEmpty(), "unknown session should have no checkpoints")
    }

    private suspend fun eventually(message: String, block: suspend () -> Boolean) {
        repeat(50) {
            if (block()) return
            delay(20)
        }
        assertTrue(block(), message)
    }
}
