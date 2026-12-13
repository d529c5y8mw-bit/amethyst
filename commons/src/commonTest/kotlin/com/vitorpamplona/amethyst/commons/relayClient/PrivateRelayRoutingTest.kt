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

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PrivateRelayRoutingTest {
    private val approved = NormalizedRelayUrl("wss://family.example/")
    private val other = NormalizedRelayUrl("wss://public.example/")

    @Test
    fun routesSubscriptionsAndPublishingToApprovedRelay() {
        val routing = PrivateRelayRouting(approved)
        val filter = Filter()
        assertEquals(mapOf(approved to listOf(filter)), routing.subscriptionTargets(mapOf(other to listOf(filter))))
        assertEquals(setOf(approved), routing.publishTargets())
        assertTrue(routing.allows(approved))
        assertFalse(routing.allows(other))
    }

    @Test
    fun missingConfigurationRoutesNothing() {
        val routing = PrivateRelayRouting(null)
        assertEquals(emptyMap(), routing.subscriptionTargets(mapOf(other to listOf(Filter()))))
        assertEquals(emptySet(), routing.publishTargets())
        assertFalse(routing.allows(approved))
    }

    @Test
    fun unsupportedConfigurationRoutesNothing() {
        val invalid =
            listOf(
                "ws://family.example/",
                "wss://family.example@public.example/",
                "wss://family.example/#fragment",
                "wss://family.example/?redirect=public.example",
                "wss://family.example:0/",
                "wss://family.example:65536/",
                "wss://family..example/",
                "wss://family.onion/",
                "wss://family.example/,wss://public.example/",
            )
        for (url in invalid) {
            val relay = NormalizedRelayUrl(url)
            val routing = PrivateRelayRouting(relay)
            assertFalse(routing.allows(relay), url)
            assertTrue(routing.publishTargets().isEmpty(), url)
            assertTrue(routing.subscriptionTargets(mapOf(other to listOf(Filter()))).isEmpty(), url)
        }
    }

    @Test
    fun explicitPortIsPartOfTheAllowlist() {
        val relay = NormalizedRelayUrl("wss://family.example:8443/")
        val routing = PrivateRelayRouting(relay)
        assertTrue(routing.allows(relay))
        assertFalse(routing.allows(approved))
        assertEquals(setOf(relay), routing.publishTargets())
    }

    @Test
    fun emptySubscriptionStaysEmpty() {
        assertEquals(emptyMap(), PrivateRelayRouting(approved).subscriptionTargets(emptyMap()))
    }
}
