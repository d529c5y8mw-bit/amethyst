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
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import java.security.SecureRandom
import java.util.Base64

private const val INVITE = 8751
const val POST = 8752
private val key = Regex("[0-9a-f]{64}")
private val onion = Regex("ws://[a-z2-7]{54}[aiqy]d[.]onion(?::([1-9][0-9]{0,4}))?/?")

fun validRelay(url: String): Boolean {
    val port = onion.matchEntire(url)?.groupValues?.get(1) ?: return false
    return port.isEmpty() || port.toInt() <= 65535
}

data class Entry(
    val id: String,
    val author: String,
    val time: Long,
    val text: String,
    val photo: ByteArray?,
    val reply: String,
)

private fun now() = System.currentTimeMillis() / 1000

// Invitations are exchanged out of band. Only the pinned organizer can
// replace a roster. A changed roster creates a new conversation epoch.
class Circle private constructor(
    val invite: Event,
    val url: String,
    val members: List<String>,
) {
    companion object {
        suspend fun create(
            owner: NostrSignerInternal,
            url: String,
            guests: List<String>,
            previous: Circle?,
        ): Circle {
            require(previous == null || previous.invite.pubKey == owner.pubKey)
            require(validRelay(url) && guests.size <= 11 && guests.all(key::matches))
            val roster = (guests + owner.pubKey).distinct().sorted()
            val version = maxOf(now(), (previous?.invite?.createdAt ?: 0) + 1)
            val event = owner.sign<Event>(version, INVITE, emptyArray(), (listOf("family/1", url) + roster).joinToString("\n"))
            return accept(event.toJson(), owner.pubKey, owner.pubKey, previous)
        }

        fun accept(
            json: String,
            owner: String,
            me: String,
            previous: Circle?,
        ): Circle {
            require(json.length <= 4096 && key.matches(owner))
            val event = Event.fromJson(json)
            require(event.pubKey == owner && event.kind == INVITE && event.tags.isEmpty() && event.verify())
            require(previous == null || (previous.invite.pubKey == owner && event.createdAt > previous.invite.createdAt))
            val lines = event.content.lines()
            require(lines.size in 3..14 && lines[0] == "family/1" && validRelay(lines[1]))
            val members = lines.drop(2)
            require(members == members.distinct().sorted() && members.all(key::matches) && owner in members && me in members)
            return Circle(event, lines[1], members)
        }
    }

    suspend fun encrypt(
        signer: NostrSignerInternal,
        text: String,
        jpeg: ByteArray? = null,
        reply: String = "",
    ): List<Event> {
        require(signer.pubKey in members && (text.isNotBlank() || jpeg != null))
        require(reply.isEmpty() || key.matches(reply))
        require(text.toByteArray().size <= 3000 && (jpeg == null || jpeg.size in 1..30000))
        val photo = jpeg?.let { Base64.getEncoder().encodeToString(it) }.orEmpty()
        val time = now()
        val id = ByteArray(32).also(SecureRandom()::nextBytes).toHexKey()
        return members.map { recipient ->
            val payload = listOf("family-post/1", invite.id, signer.pubKey, recipient, time, id, reply, photo, text).joinToString("\n")
            val cipher = signer.nip44Encrypt(payload, recipient)
            signer.sign<Event>(time, POST, arrayOf(arrayOf("p", recipient)), cipher)
        }
    }

    suspend fun decrypt(
        signer: NostrSignerInternal,
        event: Event,
    ): Entry {
        require(signer.pubKey in members && event.pubKey in members && event.kind == POST)
        require(event.tags.single().contentEquals(arrayOf("p", signer.pubKey)))
        require(event.content.length in 100..90000 && event.content.startsWith("A") && event.verify())
        val parts = signer.nip44Decrypt(event.content, event.pubKey).split('\n', limit = 9)
        require(parts.size == 9 && parts[0] == "family-post/1" && parts[1] == invite.id)
        require(parts[2] == event.pubKey && parts[3] == signer.pubKey && parts[4] == event.createdAt.toString())
        require(key.matches(parts[5]) && (parts[6].isEmpty() || key.matches(parts[6])))
        val photo = parts[7].takeIf { it.isNotEmpty() }?.let { Base64.getDecoder().decode(it) }
        require((photo == null || photo.size in 1..30000) && parts[8].toByteArray().size <= 3000)
        return Entry(parts[5], event.pubKey, event.createdAt, parts[8], photo, parts[6])
    }
}
