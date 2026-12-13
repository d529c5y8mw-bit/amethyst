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

    @Test fun pinnedOwnerAndRoster() =
        runBlocking {
            val storage = TestVault()
            val pkg = Circle.packageFor(child, storage)
            val circle = Circle.create(owner, url, listOf(pkg), null, TestVault())
            val invite = circle.invite.toJson()
            assertTrue(runCatching { Circle.accept(invite, stranger.pubKey, child, null, storage) }.isFailure)
            assertTrue(runCatching { Circle.accept(invite, owner.pubKey, stranger, null, storage) }.isFailure)
            assertTrue(runCatching { Circle.accept(invite.replace(child.pubKey, stranger.pubKey), owner.pubKey, stranger, null, storage) }.isFailure)
            assertTrue(runCatching { Circle.create(owner, url, listOf(pkg, pkg), null, TestVault()) }.isFailure)
            assertTrue(runCatching { Circle.create(owner, url, listOf(child.pubKey), null, TestVault()) }.isFailure)
        }

    @Test fun encryptedPhotoReplyAndAuthenticity() =
        runBlocking {
            val storage = TestVault()
            val circle = Circle.create(owner, url, listOf(Circle.packageFor(child, storage)), null, TestVault())
            val guest = Circle.accept(circle.invite.toJson(), owner.pubKey, child, null, storage)
            val photo = ByteArray(30000) { (it % 255).toByte() }
            val (wire, own) = circle.encrypt("privat\nzweite Zeile", photo)
            val event = Event.fromJson(wire.toJson())
            assertEquals(445, event.kind)
            assertFalse(event.toJson().contains("privat"))
            assertFalse(event.toJson().contains(child.pubKey))
            assertTrue(event.toJson().length < 95500)
            val forged = Event.fromJson(event.toJson().replace(event.sig, "0".repeat(128)))
            assertTrue(runCatching { guest.decrypt(forged) }.isFailure)
            val opened = guest.decrypt(event)
            assertEquals(own.id, opened.id)
            assertEquals("privat\nzweite Zeile", opened.text)
            assertArrayEquals(photo, opened.photo)
            val response = guest.encrypt("♥", reply = opened.id).first
            assertEquals(opened.id, circle.decrypt(response).reply)
            assertTrue(runCatching { guest.decrypt(event) }.isFailure)
            assertTrue(runCatching { circle.encrypt("", ByteArray(30001)) }.isFailure)
        }

    @Test fun restartAndNewGroupExcludesFormerMember() =
        runBlocking {
            val a = TestVault()
            val b = TestVault()
            val c = TestVault()
            val old = Circle.create(owner, url, listOf(Circle.packageFor(child, b), Circle.packageFor(stranger, c)), null, a)
            val invitation = old.invite.toJson()
            val first = Circle.accept(invitation, owner.pubKey, child, null, b)
            val former = Circle.accept(invitation, owner.pubKey, stranger, null, c)
            val wire = old.encrypt("one").first
            assertEquals("one", first.decrypt(wire).text)
            assertEquals("one", former.decrypt(wire).text)
            val restored = Circle.accept(invitation, owner.pubKey, child, null, b, restore = true)
            assertTrue(runCatching { restored.decrypt(wire) }.isFailure)
            val admin = Circle.accept(invitation, owner.pubKey, owner, null, a, restore = true)
            assertEquals("two", restored.decrypt(admin.encrypt("two").first).text)
            val fresh = Circle.create(owner, url, listOf(Circle.packageFor(child, b)), admin, a)
            val active = Circle.accept(fresh.invite.toJson(), owner.pubKey, child, restored, b)
            val next = fresh.encrypt("three").first
            assertEquals("three", active.decrypt(next).text)
            assertTrue(runCatching { former.decrypt(next) }.isFailure)
            assertTrue(runCatching { Circle.accept(invitation, owner.pubKey, child, active, b) }.isFailure)
        }
}

class TestVault : Vault {
    private val data = mutableMapOf<String, ByteArray>()

    override fun read(name: String) = data[name]?.copyOf()

    override fun write(
        name: String,
        bytes: ByteArray?,
    ) {
        if (bytes == null) data.remove(name) else data[name] = bytes.copyOf()
    }
}
