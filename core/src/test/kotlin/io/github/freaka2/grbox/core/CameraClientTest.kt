package io.github.freaka2.grbox.core

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CameraClientTest {
    private val replies = mutableMapOf<String, Pair<Int, ByteArray>>()
    private val requests = mutableListOf<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/") { exchange ->
            requests += exchange.requestMethod + " " + exchange.requestURI
            val (status, body) = replies[exchange.requestURI.toString()] ?: (404 to ByteArray(0))
            exchange.sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        start()
    }
    private val client = CameraClient("http://127.0.0.1:${server.address.port}/v1")

    @After fun stop() = server.stop(0)

    private fun reply(uri: String, body: String, status: Int = 200) {
        replies[uri] = status to body.toByteArray()
    }

    @Test fun `reads props and ignores unknown keys`() {
        reply("/v1/props", """{"errCode":200,"errMsg":"OK","model":"RICOH GR IIIx","battery":67,"hot":false}""")
        assertEquals("RICOH GR IIIx", client.props().model)
        assertEquals(67, client.props().battery)
    }

    @Test fun `lists importable files and drops unsafe names`() {
        reply(
            "/v1/photos",
            """{"errCode":200,"errMsg":"OK","dirs":[
                {"name":"100RICOH","files":["R0000001.JPG","R0000001.DNG","R0000002.MOV","NOTES.TXT","../x.JPG"]},
                {"name":"..","files":["R0000003.JPG"]},
                {"name":"101_1227","files":[]}]}""",
        )
        assertEquals(
            listOf("100RICOH/R0000001.JPG", "100RICOH/R0000001.DNG", "100RICOH/R0000002.MOV"),
            client.photos().map { it.path },
        )
        assertEquals(listOf(PhotoKind.JPEG, PhotoKind.RAW, PhotoKind.VIDEO), client.photos().map { it.kind })
    }

    @Test fun `follows the camera's 3000-file pages`() {
        fun page(range: IntRange) = range.joinToString(
            ",", """{"errCode":200,"dirs":[{"name":"100RICOH","files":[""", "]}]}",
        ) { "\"R%07d.JPG\"".format(it) }
        reply("/v1/photos", page(1..3000))
        reply("/v1/photos?after=100RICOH/R0003000.JPG", page(3001..3005))
        assertEquals(3005, client.photos().size)
        assertEquals("R0003005.JPG", client.photos().last().file)
    }

    @Test fun `reports camera errors and invalid answers`() {
        reply("/v1/photos", """{"errCode":500,"errMsg":"busy"}""")
        assertThrows(IOException::class.java) { client.photos() }
        reply("/v1/photos", "<html>")
        assertThrows(IOException::class.java) { client.photos() }
        assertThrows(IOException::class.java) { client.props() }
    }

    @Test fun `downloads the original and the thumbnail from their own URLs`() {
        val original = ByteArray(200_000) { it.toByte() }
        replies["/v1/photos/100RICOH/R0000001.JPG"] = 200 to original
        reply("/v1/photos/100RICOH/R0000001.JPG?size=thumb", "small")
        val photo = Photo("100RICOH", "R0000001.JPG")
        val out = ByteArrayOutputStream()
        var progress = 0L
        assertEquals(200_000L, client.download(photo, out) { progress = it })
        assertArrayEquals(original, out.toByteArray())
        assertEquals(200_000L, progress)
        assertEquals("small", client.thumbnail(photo).toString(Charsets.UTF_8))
    }

    @Test fun `turns the camera off with a POST`() {
        reply("/v1/device/finish", "{}")
        client.powerOff()
        assertEquals(listOf("POST /v1/device/finish"), requests)
    }

    @Test fun `fails when the connection drops mid-file`() {
        ServerSocket(0).use { socket ->
            thread {
                socket.accept().use {
                    val request = it.getInputStream().bufferedReader()
                    while (!request.readLine().isNullOrEmpty()) Unit
                    it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 100\r\n\r\npartial".toByteArray())
                }
            }
            val broken = CameraClient("http://127.0.0.1:${socket.localPort}/v1")
            assertThrows(IOException::class.java) {
                broken.download(Photo("100RICOH", "R0000001.JPG"), ByteArrayOutputStream())
            }
        }
    }
}
