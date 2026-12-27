package io.daywatch.app.domain.local

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

class ModelDownloadTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val content = ByteArray(1_000_000) { (it % 251).toByte() }
    private val client = OkHttpClient.Builder().retryOnConnectionFailure(false).build()
    private lateinit var server: ServerSocket
    private val target get() = File(folder.root, "model.bin")

    @Before
    fun openServer() {
        server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
    }

    @After
    fun closeServer() {
        server.close()
        client.connectionPool.evictAll()
    }

    /** Answers one request with [sentBytes] of the content, then closes or, with [stall], keeps waiting. */
    private fun serve(sentBytes: Int, stall: Boolean = false): String {
        thread(isDaemon = true) {
            runCatching {
                server.accept().use { socket ->
                    val reader = socket.getInputStream().bufferedReader()
                    while (reader.readLine().isNotEmpty()) Unit
                    val out = socket.getOutputStream()
                    out.write("HTTP/1.1 200 OK\r\nContent-Length: ${content.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    if (stall) {
                        // Trickle, so the download is always in the middle when it is cancelled
                        for (byte in content) {
                            out.write(byte.toInt())
                            out.flush()
                            Thread.sleep(5)
                        }
                    } else {
                        out.write(content, 0, sentBytes)
                    }
                    out.flush()
                }
            }
        }
        return "http://127.0.0.1:${server.localPort}/model"
    }

    private fun assertNothingLeft() = assertEquals(emptyList<String>(), folder.root.list()!!.toList())

    @Test
    fun aFullDownloadIsKept() = runBlocking {
        client.downloadModel(serve(content.size), target) { _, _ -> }
        assertArrayEquals(content, target.readBytes())
        assertEquals(listOf("model.bin"), folder.root.list()!!.toList())
    }

    @Test
    fun aCancelledDownloadLeavesNothing() = runBlocking {
        val url = serve(0, stall = true)
        val download = async(Dispatchers.IO) {
            client.downloadModel(url, target) { _, _ -> coroutineContext[kotlinx.coroutines.Job]!!.cancel() }
        }
        val failure = runCatching { download.await() }.exceptionOrNull()
        assertTrue("$failure", failure is CancellationException)
        assertNothingLeft()
    }

    @Test
    fun aCutOffDownloadLeavesNothing() = runBlocking {
        val url = serve(content.size / 2)
        val failure = runCatching { client.downloadModel(url, target) { _, _ -> } }.exceptionOrNull()
        assertTrue("$failure", failure != null)
        assertNothingLeft()
    }

    @Test
    fun aCutOffModelFromAnOlderVersionIsNotReady() {
        fun file(name: String, bytes: Long) = File(folder.root, name).apply {
            java.io.RandomAccessFile(this, "rw").use { it.setLength(bytes) }
        }
        val whole = SttPackFiles(
            encoderFile = file("encoder", 112_442_483L),
            decoderFile = file("decoder", 262_226_114L),
            tokensFile = file("tokens", 816_730L),
            vadFile = file("vad", 2_313_101L)
        )
        assertTrue(whole.isReady)
        assertTrue(!whole.copy(decoderFile = file("cut", 16_000_000L)).isReady)
    }
}
