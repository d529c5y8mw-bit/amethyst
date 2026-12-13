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
package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PrivateRelaySocketTest {
    private val family = NormalizedRelayUrl("wss://family.local/")
    private val other = NormalizedRelayUrl("wss://public.example/")
    private val routing = PrivateRelayRouting.fromSetting(family.url)
    private val base = OkHttpClient()

    @Test
    fun privatePolicyAndTransportMustBothPermitDialing() {
        val builder = relaySocketBuilder(routing, { base }, { true })
        assertTrue(builder.canConnect(family))
        assertFalse(builder.canConnect(other))
        assertFalse(relaySocketBuilder(routing, { base }, { false }).canConnect(family))
        assertFalse(relaySocketBuilder(PrivateRelayRouting.fromSetting(""), { base }, { true }).canConnect(family))
        assertFalse(builder.httpClient(family).followRedirects)
        assertFalse(builder.httpClient(family).followSslRedirects)
        assertSame(base, relaySocketBuilder(null, { base }, { true }).httpClient(other))
    }

    @Test
    fun rejectsDirectCallsAndRewrittenDestinationsBeforeNetwork() {
        val request = Request.Builder().url(family.url).build()
        val rewritten =
            base
                .newBuilder()
                .addInterceptor { chain ->
                    chain.proceed(
                        chain
                            .request()
                            .newBuilder()
                            .url(other.url)
                            .build(),
                    )
                }.build()

        fun outcome(
            relay: NormalizedRelayUrl,
            client: OkHttpClient,
        ): String? {
            val guarded = relaySocketBuilder(routing, { client }, { true }).httpClient(relay)
            val probe = guarded.newBuilder().addInterceptor { throw IOException("Reached transport") }.build()
            return assertFailsWith<IOException> { probe.newCall(request).execute().close() }.message
        }
        assertEquals("Reached transport", outcome(family, base))
        assertEquals("Private relay destination rejected", outcome(other, base))
        assertEquals("Private relay destination rejected", outcome(family, rewritten))
    }
}
