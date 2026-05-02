package koogbench.task15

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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RagKnowledgeBaseAgentTest {

    private val documents = listOf(
        KnowledgeDocument("refund-policy", "refund customers within 30 days with a receipt"),
        KnowledgeDocument("pricing", "enterprise pricing is negotiated annually"),
        KnowledgeDocument("security", "security reviews require two business days"),
    )

    @Test
    fun `retrieves_refund_policy through knowledge base tool`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowSearchKnowledgeBase,
                ShadowSearchKnowledgeBase.Args(query = "refund", count = 2),
            ) onRequestContains "refund"
            mockLLMAnswer("Refunds are available within 30 days with a receipt.") onRequestContains "refund-policy"
        }
        val agent = buildAgent(mock, documents) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("What is the refund policy?")

        assertTrue(recorder.called("search_knowledge_base"), "expected RAG search; got ${recorder.toolNames()}")
        assertContains(result, "30 days")
        val searchArgs = recorder.callsTo("search_knowledge_base").single().args
        assertContains(searchArgs, "refund")
        assertFalse(result.contains("enterprise pricing"), "answer should not use unrelated pricing doc")
    }

    @Test
    fun `falls_back_when_no_document_matches`() = runTest {
        val mock = getMockExecutor {
            mockLLMToolCall(
                ShadowSearchKnowledgeBase,
                ShadowSearchKnowledgeBase.Args(query = "shipping", count = 2),
            ) onRequestContains "shipping"
            mockLLMAnswer("I don't know.") onRequestContains "No relevant documents"
        }
        val agent = buildAgent(mock, documents)

        val result = agent.run("What is the shipping policy?")

        assertContains(result, "don't know")
    }
}

private object ShadowSearchKnowledgeBase : SimpleTool<ShadowSearchKnowledgeBase.Args>(
    argsSerializer = Args.serializer(),
    name = "search_knowledge_base",
    description = "shadow search",
) {
    @Serializable
    data class Args(
        @property:LLMDescription("Search query") val query: String,
        @property:LLMDescription("Maximum number of documents") val count: Int,
    )

    override suspend fun execute(args: Args): String = error("never")
}
