package koogbench.task05

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FunctionalAgentToolsTest {

    @Test
    fun `adds_then_lists in a single agent run`() = runTest {
        val notebook = Notebook()
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowAddNote, ShadowAddNote.Args("meeting at 3")) onRequestContains "what's in the notebook"
            mockLLMToolCall(ShadowListNotes, NoArgs()) onRequestContains "Added note:"
            mockLLMAnswer("You currently have one note: meeting at 3.").asDefaultResponse
        }
        val agent = buildAgent(mock, notebook) {
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("Add a note that says 'meeting at 3' and then tell me what's in the notebook.")

        val tools = recorder.toolNames()
        assertTrue(tools.contains("addNote"), "expected addNote in $tools")
        assertTrue(tools.contains("listNotes"), "expected listNotes in $tools")
        assertEquals(listOf("meeting at 3"), notebook.list(), "notebook should hold the single added note")
        assertContains(result, "meeting at 3")
    }

    @Test
    fun `searches_existing notes by keyword`() = runTest {
        val notebook = Notebook().apply {
            add("buy milk")
            add("call dentist")
            add("submit thesis chapter")
        }
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowSearchNotes, ShadowSearchNotes.Args("thesis")) onRequestContains "Find anything"
            mockLLMAnswer("You have one note about thesis: submit thesis chapter.").asDefaultResponse
        }
        val agent = buildAgent(mock, notebook) {
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("Find anything in my notebook about thesis.")

        assertTrue(
            recorder.called("searchNotes"),
            "expected searchNotes; got ${recorder.toolNames()}",
        )
        assertContains(result, "thesis")
        assertEquals(3, notebook.list().size, "search must not mutate the notebook")
    }
}

@Serializable
private class NoArgs

private object ShadowAddNote : SimpleTool<ShadowAddNote.Args>(
    argsSerializer = Args.serializer(),
    name = "addNote",
    description = "shadow addNote",
) {
    @Serializable
    data class Args(@property:LLMDescription("content") val content: String)
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowListNotes : SimpleTool<NoArgs>(
    argsSerializer = NoArgs.serializer(),
    name = "listNotes",
    description = "shadow listNotes",
) {
    override suspend fun execute(args: NoArgs): String = error("never")
}

private object ShadowSearchNotes : SimpleTool<ShadowSearchNotes.Args>(
    argsSerializer = Args.serializer(),
    name = "searchNotes",
    description = "shadow searchNotes",
) {
    @Serializable
    data class Args(@property:LLMDescription("query") val query: String)
    override suspend fun execute(args: Args): String = error("never")
}
