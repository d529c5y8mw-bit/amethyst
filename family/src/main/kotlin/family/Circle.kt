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

import com.vitorpamplona.marmot.appComponents.GroupProfileV1
import com.vitorpamplona.marmot.client.MarmotIngestResult
import com.vitorpamplona.marmot.client.MarmotManager
import com.vitorpamplona.marmot.client.MarmotPublisher
import com.vitorpamplona.marmot.client.ingest
import com.vitorpamplona.marmot.groups.MlsGroupStateStore
import com.vitorpamplona.marmot.mip00KeyPackages.KeyPackageBundleStore
import com.vitorpamplona.quartz.marmot.mip00KeyPackages.KeyPackageEvent
import com.vitorpamplona.quartz.marmot.mip03GroupMessages.GroupEvent
import com.vitorpamplona.quartz.nip01Core.core.Event
import com.vitorpamplona.quartz.nip01Core.core.toHexKey
import com.vitorpamplona.quartz.nip01Core.crypto.verify
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import java.security.SecureRandom
import java.util.Base64

private const val INVITE = 8751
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

// The Android implementation encrypts each value before writing it to disk.
interface Vault {
    fun read(name: String): ByteArray?

    fun write(
        name: String,
        bytes: ByteArray?,
    )
}

private class Packages(
    private val vault: Vault,
) : KeyPackageBundleStore {
    override suspend fun save(snapshot: ByteArray) = vault.write("mls-packages", snapshot)

    override suspend fun load() = vault.read("mls-packages")

    override suspend fun delete() = vault.write("mls-packages", null)
}

private class State(
    private val id: String,
    private val vault: Vault,
) : MlsGroupStateStore {
    private fun checkId(value: String) = require(value == id && key.matches(id))

    override suspend fun save(
        nostrGroupId: String,
        state: ByteArray,
    ) {
        checkId(nostrGroupId)
        vault.write("group-$id", state)
    }

    override suspend fun load(nostrGroupId: String): ByteArray? {
        checkId(nostrGroupId)
        return vault.read("group-$id")
    }

    override suspend fun listGroups() = if (load(id) == null) emptyList() else listOf(id)

    override suspend fun delete(nostrGroupId: String) {
        checkId(nostrGroupId)
        vault.write("group-$id", null)
        vault.write("epochs-$id", null)
    }

    override suspend fun saveRetainedEpochs(
        nostrGroupId: String,
        retainedSecrets: List<ByteArray>,
    ) {
        checkId(nostrGroupId)
        vault.write("epochs-$id", retainedSecrets.joinToString("\n") { Base64.getEncoder().encodeToString(it) }.toByteArray())
    }

    override suspend fun loadRetainedEpochs(nostrGroupId: String): List<ByteArray> {
        checkId(nostrGroupId)
        return vault
            .read("epochs-$id")
            ?.decodeToString()
            ?.lines()
            ?.filter { it.isNotEmpty() }
            ?.map { Base64.getDecoder().decode(it) }
            .orEmpty()
    }
}

// Only founding members are added. Deliver the signed Welcome bundle out of band.
// No relay discovery or implicit publishing is allowed from the manager.
private fun manager(
    signer: NostrSignerInternal,
    vault: Vault,
    id: String,
) = MarmotManager(signer, State(id, vault), keyPackageStore = Packages(vault), publisher = MarmotPublisher { _, _ -> false })

class Circle private constructor(
    val invite: Event,
    val url: String,
    val members: List<String>,
    val id: String,
    private val engine: MarmotManager,
) {
    companion object {
        suspend fun packageFor(
            signer: NostrSignerInternal,
            vault: Vault,
        ): String = manager(signer, vault, "0".repeat(64)).apply { restoreAll() }.generateKeyPackageEvent(relays = emptyList()).toJson()

        suspend fun create(
            owner: NostrSignerInternal,
            url: String,
            guests: List<String>,
            previous: Circle?,
            vault: Vault,
        ): Circle {
            require(previous == null || previous.invite.pubKey == owner.pubKey)
            require(validRelay(url) && guests.size in 1..11)
            val packages =
                guests.map {
                    require(it.length <= 32768)
                    val kp = Event.fromJson(it) as KeyPackageEvent
                    require(kp.verify() && kp.pubKey != owner.pubKey)
                    kp
                }
            val roster = (packages.map { it.pubKey } + owner.pubKey).sorted()
            require(roster.distinct() == roster)
            val id = ByteArray(32).also(SecureRandom()::nextBytes).toHexKey()
            val engine = manager(owner, vault, id)
            engine.createCurrentProfileGroup(nostrGroupId = id, relays = listOf(url), profile = GroupProfileV1("Family", ""))
            val welcomes = engine.addMembers(id, packages, emptyList()).second
            require(welcomes.map { it.recipientPubKey }.sorted() == roster - owner.pubKey)
            val version = maxOf(now(), (previous?.invite?.createdAt ?: 0) + 1)
            val lines =
                listOf("family-marmot/1", url, id, roster.joinToString(",")) +
                    welcomes.map { it.recipientPubKey + " " + it.giftWrapEvent.toJson() }
            val event = owner.sign<Event>(version, INVITE, emptyArray(), lines.joinToString("\n"))
            return checked(event, engine)
        }

        private fun checked(
            event: Event,
            engine: MarmotManager,
        ): Circle {
            val lines = event.content.lines()
            val id = lines[2]
            val members = lines[3].split(",")
            require(engine.isMember(id) && engine.memberPubkeys(id).map { it.pubkey }.sorted() == members)
            require(engine.memberPubkeys(id).single { it.leafIndex == 0 }.pubkey == event.pubKey)
            return Circle(event, lines[1], members, id, engine)
        }

        suspend fun accept(
            json: String,
            owner: String,
            me: NostrSignerInternal,
            previous: Circle?,
            vault: Vault,
            restore: Boolean = false,
        ): Circle {
            require(json.length <= 512000 && key.matches(owner))
            val event = Event.fromJson(json)
            require(event.pubKey == owner && event.kind == INVITE && event.tags.isEmpty() && event.verify())
            require(previous == null || (previous.invite.pubKey == owner && event.createdAt > previous.invite.createdAt))
            val lines = event.content.lines()
            require(lines.size in 5..15 && lines[0] == "family-marmot/1" && validRelay(lines[1]))
            val id = lines[2]
            val members = lines[3].split(",")
            require(key.matches(id) && id != previous?.id && members.size == lines.size - 3)
            require(members == members.distinct().sorted() && members.all(key::matches) && owner in members && me.pubKey in members)
            val engine = manager(me, vault, id)
            if (restore) {
                engine.restoreAll()
            } else {
                require(vault.read("group-$id") == null)
                engine.restoreAll()
                val packet = lines.drop(4).single { it.startsWith(me.pubKey + " ") }
                val wrap = Event.fromJson(packet.substringAfter(' '))
                require(wrap.verify())
                val joined = engine.ingest(wrap)
                require(joined is MarmotIngestResult.JoinedGroup)
                require(joined.nostrGroupId == id)
            }
            return checked(event, engine)
        }
    }

    internal val entries = linkedMapOf<String, Entry>()

    private fun checkRoster() {
        check(engine.isMember(id) && engine.memberPubkeys(id).map { it.pubkey }.sorted() == members)
    }

    fun subscription() = """["REQ","family",{"kinds":[${GroupEvent.KIND}],"#h":["$id"],"limit":80}]"""

    suspend fun encrypt(
        text: String,
        jpeg: ByteArray? = null,
        reply: String = "",
    ): Pair<Event, Entry> {
        checkRoster()
        require(text.isNotBlank() || jpeg != null)
        require(reply.isEmpty() || key.matches(reply))
        require(text.toByteArray().size <= 3000 && (jpeg == null || jpeg.size in 1..30000))
        val photo = jpeg?.let { Base64.getEncoder().encodeToString(it) }.orEmpty()
        val message = engine.buildTextMessage(id, "family-post/2\n$reply\n$photo\n$text")
        return message.outbound.signedEvent to parse(message.innerEvent)
    }

    private fun parse(inner: Event): Entry {
        val parts = inner.content.split('\n', limit = 4)
        require(parts.size == 4 && parts[0] == "family-post/2" && inner.pubKey in members)
        require(parts[1].isEmpty() || key.matches(parts[1]))
        val photo = parts[2].takeIf { it.isNotEmpty() }?.let { Base64.getDecoder().decode(it) }
        require((photo == null || photo.size in 1..30000) && parts[3].toByteArray().size <= 3000)
        return Entry(inner.id, inner.pubKey, inner.createdAt, parts[3], photo, parts[1])
    }

    suspend fun decrypt(event: Event): Entry {
        require(event is GroupEvent && event.verify())
        require(event.tags.any { it.firstOrNull() == "h" && it.getOrNull(1) == id })
        val result = engine.ingest(event)
        engine.flushReceivedState()
        checkRoster()
        require(result is MarmotIngestResult.Message)
        val message = result.inner
        val inner = requireNotNull(message.innerEvent)
        require(message.groupId == id)
        require(engine.memberPubkeys(id).single { it.leafIndex == message.senderLeafIndex }.pubkey == inner.pubKey)
        return parse(inner)
    }
}
