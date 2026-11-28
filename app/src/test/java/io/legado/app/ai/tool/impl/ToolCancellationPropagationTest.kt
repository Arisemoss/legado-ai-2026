package io.legado.app.ai.tool.impl

import io.legado.app.ai.bridge.BookFetcher
import io.legado.app.ai.bridge.BookSourceAnalyzer
import io.legado.app.ai.tool.ToolContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 锁定工具层对「协程取消」的传播语义。
 *
 * 回归点：工具 execute 内部若用普通 runCatching 包裹 suspend 桥调用，
 * CancellationException 会被收敛成 ToolResult 错误——取消被谎报为「工具失败」，
 * 且 ToolExecutor 的 withTimeoutOrNull 45s 超时安全网失效。
 * 约定：工具内包裹 suspend 调用必须用 runCatchingCancellable，取消原样抛出。
 */
class ToolCancellationPropagationTest {

    private val ctx = ToolContext(sessionId = 1L)

    private val cancellingFetcher = object : BookFetcher {
        override suspend fun search(keyword: String, limit: Int): List<Map<String, Any>> =
            throw CancellationException("cancelled")

        override suspend fun recommendByName(name: String): List<Map<String, Any>> =
            throw CancellationException("cancelled")
    }

    private val cancellingAnalyzer = object : BookSourceAnalyzer {
        override suspend fun list(): List<Map<String, Any>> =
            throw CancellationException("cancelled")

        override suspend fun rules(url: String): Map<String, Any> =
            throw CancellationException("cancelled")

        override suspend fun test(url: String): Map<String, Any> =
            throw CancellationException("cancelled")
    }

    @Test(expected = CancellationException::class)
    fun `search tool rethrows cancellation instead of returning error result`() {
        runBlocking {
            SearchBooksTool(cancellingFetcher).execute(ctx, mapOf("keyword" to "x"))
        }
    }

    @Test(expected = CancellationException::class)
    fun `source analyzer tool rethrows cancellation`() {
        runBlocking {
            AnalyzeBookSourceTool(cancellingAnalyzer).execute(ctx, mapOf("sourceUrl" to "https://example.com/s.json"))
        }
    }

    @Test
    fun `ordinary failure still becomes error tool result`() {
        val failingFetcher = object : BookFetcher {
            override suspend fun search(keyword: String, limit: Int): List<Map<String, Any>> =
                throw RuntimeException("boom")

            override suspend fun recommendByName(name: String): List<Map<String, Any>> =
                throw RuntimeException("boom")
        }
        runBlocking {
            val r = SearchBooksTool(failingFetcher).execute(ctx, mapOf("keyword" to "x"))
            assertTrue("普通异常仍应收敛为错误结果", r.text.contains("error"))
            assertFalse(r.text.isBlank())
        }
    }
}