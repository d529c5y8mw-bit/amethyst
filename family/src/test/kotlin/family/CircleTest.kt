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
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CircleTest {
    private val owner = NostrSignerInternal(KeyPair())
    private val child = NostrSignerInternal(KeyPair())
    private val stranger = NostrSignerInternal(KeyPair())
    private val url = "ws://" + "a".repeat(55) + "d.onion"

    @Test fun relayRestrictions() {
        assertTrue(validRelay(url))
        assertTrue(validRelay("$url:9000/"))
        listOf("ws://public.example", "wss://example.onion", "$url.example", "$url@evil", "$url:0", "$url:65536", "$url/path").forEach {
            assertFalse(validRelay(it))
        }
    }

    @Test fun invitationAndRevocation() =
        runBlocking {
            val circle = Circle.create(owner, url, listOf(child.pubKey), null)
            val invite = circle.invite.toJson()
            assertTrue(runCatching { Circle.accept(invite, stranger.pubKey, child.pubKey, null) }.isFailure)
            assertTrue(runCatching { Circle.accept(invite, owner.pubKey, stranger.pubKey, null) }.isFailure)
            assertTrue(runCatching { Circle.accept(invite.replace(child.pubKey, stranger.pubKey), owner.pubKey, stranger.pubKey, null) }.isFailure)
            val next = Circle.create(owner, url, emptyList(), circle)
            assertTrue(runCatching { Circle.accept(invite, owner.pubKey, owner.pubKey, next) }.isFailure)
            assertTrue(runCatching { next.encrypt(child, "x") }.isFailure)
            assertTrue(runCatching { circle.decrypt(child, next.encrypt(owner, "y").single()) }.isFailure)
        }

    @Test fun encryptedPhotoReplyAndAuthenticity() =
        runBlocking {
            val circle = Circle.create(owner, url, listOf(child.pubKey), null)
            val guest = Circle.accept(circle.invite.toJson(), owner.pubKey, child.pubKey, null)
            val photo = ByteArray(30000) { (it % 255).toByte() }
            val events = circle.encrypt(owner, "privat\nzweite Zeile", photo)
            assertEquals(2, events.size)
            val event = Event.fromJson(events.single { it.tags.single()[1] == child.pubKey }.toJson())
            assertFalse(event.toJson().contains("privat"))
            val opened = guest.decrypt(child, event)
            assertEquals("privat\nzweite Zeile", opened.text)
            assertArrayEquals(photo, opened.photo)
            val response = guest.encrypt(child, "♥", reply = opened.id).single { it.tags.single()[1] == owner.pubKey }
            assertEquals(opened.id, circle.decrypt(owner, response).reply)
            assertTrue(runCatching { circle.decrypt(stranger, event) }.isFailure)
            assertTrue(runCatching { stranger.nip44Decrypt(event.content, owner.pubKey) }.isFailure)
            val forged = Event.fromJson(event.toJson().replace(event.sig, "0".repeat(128)))
            assertTrue(runCatching { guest.decrypt(child, forged) }.isFailure)
            assertTrue(runCatching { circle.encrypt(owner, "", ByteArray(30001)) }.isFailure)
        }
}
