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
import com.vitorpamplona.quartz.nip01Core.relay.normalizer.RelayUrlNormalizer

/**
 * Routing policy only. Socket-level enforcement must be installed separately.
 * A null approved relay deliberately routes nothing.
 */
class PrivateRelayRouting internal constructor(
    configuredRelay: NormalizedRelayUrl?,
) {
    companion object {
        // Check the original input before the normalizer can repair malformed URLs.
        fun fromSetting(value: String): PrivateRelayRouting = PrivateRelayRouting(if (isSupportedEndpoint(value)) RelayUrlNormalizer.normalizeOrNull(value) else null)
    }

    private val approvedRelay = configuredRelay?.takeIf { isSupportedEndpoint(it.url) }

    fun allows(relay: NormalizedRelayUrl): Boolean = approvedRelay != null && relay == approvedRelay

    fun publishTargets(): Set<NormalizedRelayUrl> = approvedRelay?.let { setOf(it) } ?: emptySet()

    fun subscriptionTargets(filters: Map<NormalizedRelayUrl, List<Filter>>): Map<NormalizedRelayUrl, List<Filter>> {
        val relay = approvedRelay ?: return emptyMap()
        val combined = filters.values.flatten().distinct()
        return if (combined.isEmpty()) emptyMap() else mapOf(relay to combined)
    }
}

// Initially accept only secure DNS endpoints at the root path. Keep onion
// endpoints disabled until the transport can guarantee Tor-only connections.
private val endpoint = Regex("""wss://([a-z0-9.-]{1,253})(?::([1-9][0-9]{0,4}))?/?""")
private val dnsLabel = Regex("""[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?""")

private fun isSupportedEndpoint(url: String): Boolean {
    val (host, port) = endpoint.matchEntire(url)?.destructured ?: return false
    if (port.isNotEmpty() && port.toInt() > 65535) return false
    val labels = host.split('.')
    return labels.size > 1 &&
        labels.last() != "onion" &&
        labels.last().any { it in 'a'..'z' } &&
        labels.all { dnsLabel.matches(it) }
}
