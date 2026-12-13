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
import com.vitorpamplona.quartz.nip01Core.signers.NostrSignerInternal
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

internal fun torClient(port: Int): OkHttpClient {
    require(port in 1024..65535)
    return OkHttpClient
        .Builder()
        .proxy(Proxy(Proxy.Type.SOCKS, InetSocketAddress("127.0.0.1", port)))
        .dns { throw UnknownHostException("Local DNS disabled") }
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .connectTimeout(90, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .pingInterval(45, TimeUnit.SECONDS)
        .build()
}

internal fun connect(
    circle: Circle,
    port: Int,
    listener: WebSocketListener,
): WebSocket {
    require(validRelay(circle.url))
    val request = Request.Builder().url(circle.url).build()
    return torClient(port).newWebSocket(request, listener)
}

// Confine this session to the single worker thread. Never open relay hints,
// fetch media or render URLs embedded in a post.
class Session(
    private val circle: Circle,
    private val signer: NostrSignerInternal,
) {
    init {
        require(signer.pubKey in circle.members)
    }

    private var outgoing: Entry? = null
    private var challenge: String? = null
    private var authId: String? = null
    private val pending = mutableSetOf<String>()
    private val accepted = mutableSetOf<String>()
    private val entries = circle.entries
    val feed get() = entries.values.sortedByDescending { it.time }

    fun subscription() = circle.subscription()

    private fun remember(entry: Entry) {
        entries[entry.author + entry.id] = entry
        if (entries.size > 80) entries.remove(entries.values.minBy { it.time }.let { it.author + it.id })
    }

    suspend fun publish(
        text: String,
        photo: ByteArray?,
        reply: String,
        send: (String) -> Boolean,
    ) {
        check(pending.isEmpty())
        val (event, entry) = circle.encrypt(text, photo, reply)
        check(send("""["EVENT",${event.toJson()}]"""))
        outgoing = entry
        pending.add(event.id)
    }

    suspend fun receive(
        raw: String,
        send: (String) -> Boolean = { false },
    ): String? {
        if (raw.length > 96000) return null
        try {
            val frame = Json.parseToJsonElement(raw).jsonArray
            when (frame[0].jsonPrimitive.content) {
                "OK" -> {
                    val id = frame[1].jsonPrimitive.content
                    if (authId == id) {
                        authId = null
                        return if (frame[2].toString() == "true" && send(subscription())) null else "restricted"
                    }
                    if (!pending.remove(id)) return null
                    val own = outgoing ?: return null
                    outgoing = null
                    if (frame[2].toString() != "true") return "rejected"
                    remember(own)
                    return "confirmed"
                }

                "AUTH" -> {
                    val token = frame[1].jsonPrimitive.content
                    if (challenge != null || token.length !in 1..512) return null
                    challenge = token
                    val auth =
                        signer.sign<Event>(
                            System.currentTimeMillis() / 1000,
                            22242,
                            arrayOf(arrayOf("relay", circle.url), arrayOf("challenge", token)),
                            "",
                        )
                    authId = auth.id
                    if (!send("""["AUTH",${auth.toJson()}]""")) return "restricted"
                }

                "CLOSED" -> {
                    if (authId == null) return "restricted"
                }

                "EVENT" -> {
                    if (frame[1].jsonPrimitive.content != "family") return null
                    val event = Event.fromJson(frame[2].toString())
                    if (event.id in accepted) return null
                    val entry = circle.decrypt(event)
                    if (entry.time > System.currentTimeMillis() / 1000 + 300) return null
                    if (accepted.size >= 512) accepted.remove(accepted.first())
                    accepted.add(event.id)
                    val key = entry.author + entry.id
                    if (key in entries) return null
                    remember(entry)
                    return "feed"
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Invalid frames and unauthenticated posts are never displayed.
        }
        return null
    }
}
