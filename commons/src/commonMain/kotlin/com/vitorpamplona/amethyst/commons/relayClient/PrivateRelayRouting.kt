package com.vitorpamplona.amethyst.commons.relayClient

import com.vitorpamplona.quartz.nip01Core.relay.filters.Filter
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.NormalizedRelayUrl

/**
 * Routing policy only. Socket-level enforcement must be installed separately.
 * A null approved relay deliberately routes nothing.
 */
internal class PrivateRelayRouting(
    private val approvedRelay: NormalizedRelayUrl?,
) {
    fun allows(relay: NormalizedRelayUrl): Boolean =
        approvedRelay != null && relay == approvedRelay

    fun publishTargets(): Set<NormalizedRelayUrl> =
        approvedRelay?.let { setOf(it) } ?: emptySet()

    fun subscriptionTargets(
        filters: Map<NormalizedRelayUrl, List<Filter>>,
    ): Map<NormalizedRelayUrl, List<Filter>> {
        val relay = approvedRelay ?: return emptyMap()
        val combined = filters.values.flatten().distinct()
        return if (combined.isEmpty()) emptyMap() else mapOf(relay to combined)
    }
}
