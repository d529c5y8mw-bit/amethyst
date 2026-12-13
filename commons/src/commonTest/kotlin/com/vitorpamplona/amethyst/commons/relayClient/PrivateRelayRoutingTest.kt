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
    fun emptySubscriptionStaysEmpty() {
        assertEquals(emptyMap(), PrivateRelayRouting(approved).subscriptionTargets(emptyMap()))
    }
}
