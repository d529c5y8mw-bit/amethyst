/*
 * Copyright (c) 2025 Vitor Pamplona
 *
 * Permission is hereby granted, free of charge, to any person obtaining a copy of
 * this software and associated documentation files (the "Software"), to deal in
 * the Software without restriction, including without limitation the rights to use,
 * copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the
 * Software, and to permit persons to whom the Software is furnished to do so,
 * subject to the following conditions:
 *
 * The above copyright notice and this permission notice shall be included in all
 * copies or substantial portions of the Software.
 *
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS
 * FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
 * COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN
 * AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
 * WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
 */
package family

import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.crypto.KeyPair
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import okhttp3.WebSocketListener
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.UnknownHostException

class TransportTest {
    private val sender = NostrSignerInternal(KeyPair())
    private val receiver = NostrSignerInternal(KeyPair())
    private val url = "ws://" + "a".repeat(55) + "d.onion"

    private val vault = TestVault()

    private suspend fun circle() = Circle.create(sender, url, listOf(Circle.packageFor(receiver, vault)), null, TestVault())

    @Test fun socksReceivesAnUnresolvedOnionName() {
        val group = runBlocking { circle() }
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            server.soTimeout = 5000
            val socket = connect(group, server.localPort, object : WebSocketListener() {})
            try {
                server.accept().use { client ->
                    client.soTimeout = 5000
                    val input = DataInputStream(client.getInputStream())
                    assertEquals(5, input.readUnsignedByte())
                    val methods = ByteArray(input.readUnsignedByte())
                    input.readFully(methods)
                    assertTrue(0.toByte() in methods)
                    client.getOutputStream().write(byteArrayOf(5, 0))
                    assertEquals(5, input.readUnsignedByte())
                    assertEquals(1, input.readUnsignedByte())
                    assertEquals(0, input.readUnsignedByte())
                    assertEquals(3, input.readUnsignedByte())
                    val host = ByteArray(input.readUnsignedByte())
                    input.readFully(host)
                    assertEquals(group.url.removePrefix("ws://"), host.decodeToString())
                    assertEquals(80, input.readUnsignedShort())
                }
            } finally {
                socket.cancel()
            }
        }
    }

    @Test fun torOnly() {
        val client = torClient(39001)
        assertEquals(Proxy.Type.SOCKS, client.proxy?.type())
        assertFalse(client.followRedirects)
        assertFalse(client.followSslRedirects)
        assertThrows(UnknownHostException::class.java) { client.dns.lookup("relay.example") }
        assertTrue(runCatching { torClient(0) }.isFailure)
    }

    @Test fun authenticatedGroupFeedAndRejection() =
        runBlocking {
            val circle = circle()
            val session = Session(circle, sender)
            val inbox = Session(Circle.accept(circle.invite.toJson(), sender.pubKey, receiver, null, vault), receiver)
            val sent = mutableListOf<String>()
            session.publish("geheim", null, "", sent::add)
            assertEquals(1, sent.size)
            assertFalse(sent.joinToString().contains("geheim"))
            for ((i, frame) in sent.withIndex()) {
                val event = Event.fromJson(Json.parseToJsonElement(frame).jsonArray[1].toString())
                val raw = """["EVENT","family",${event.toJson()}]"""
                inbox.receive(raw)
                assertNull(inbox.receive(raw))
                assertEquals("rejected", session.receive("""["OK","${event.id}",${i == 1},""]"""))
            }
            assertEquals("geheim", inbox.feed.single().text)
            assertTrue(session.feed.isEmpty())
            assertNull(inbox.receive("bad"))
            assertNull(inbox.receive("""["EVENT","family",{}]"""))
        }

    @Test fun confirmedPostSurvivesReconnectWithoutReplayingMls() =
        runBlocking {
            val group = circle()
            val session = Session(group, sender)
            val sent = mutableListOf<String>()
            assertTrue(session.subscription().contains(group.id))
            session.publish("hello", null, "", sent::add)
            val wire = Event.fromJson(Json.parseToJsonElement(sent.single()).jsonArray[1].toString())
            assertEquals("confirmed", session.receive("""["OK","${wire.id}",true,""]"""))
            assertEquals("hello", Session(group, sender).feed.single().text)
        }

    @Test fun challengeIsSignedOnlyForConfiguredRelay() =
        runBlocking {
            val session = Session(circle(), sender)
            val sent = mutableListOf<String>()
            session.receive("""["AUTH","abc"]""", sent::add)
            val proof = Event.fromJson(Json.parseToJsonElement(sent.single()).jsonArray[1].toString())
            assertTrue(proof.verify())
            assertEquals(22242, proof.kind)
            assertEquals(url, proof.tags[0][1])
            assertEquals("abc", proof.tags[1][1])
            session.receive("""["OK","${proof.id}",true,""]""", sent::add)
            assertEquals(session.subscription(), sent.last())
        }
}
