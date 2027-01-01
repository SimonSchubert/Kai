package com.inspiredandroid.kai.network

import com.inspiredandroid.kai.data.Service
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetSocketAddress
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ModelCatalogTest {
    @Test
    fun `a successful status cannot turn an error with stale rows into a valid catalog`() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val replies = listOf(
            """{"error":{"message":"private upstream detail"},"data":[{"id":"stale"}]}""",
            """{"error":null,"data":[]}""",
            """{"data":[{"id":"live"}]}""",
        ).iterator()
        server.createContext("/v1/models") { exchange ->
            val body = replies.next().toByteArray()
            exchange.responseHeaders.set("Content-Type", "application/json")
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        try {
            runBlocking {
                val client = Requests()
                val credentials = ServiceCredentials(baseUrl = "http://127.0.0.1:${server.address.port}/v1")
                suspend fun listModels() = client.getOpenAICompatibleModels(Service.OpenAICompatible, credentials)
                val error = listModels().exceptionOrNull()
                assertIs<OpenAICompatibleGenericException>(error)
                assertTrue("private upstream detail" !in error.message.orEmpty())
                assertTrue(listModels().getOrThrow().data.isEmpty())
                assertEquals("live", listModels().getOrThrow().data.single().id)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun `a blank Xindu key fails before making a model request`() = runBlocking {
        val client = Requests()
        for (key in listOf("", "   ")) {
            val result = client.getOpenAICompatibleModels(Service.Xindu, ServiceCredentials(apiKey = key))
            assertIs<OpenAICompatibleInvalidApiKeyException>(result.exceptionOrNull())
        }
    }
}
