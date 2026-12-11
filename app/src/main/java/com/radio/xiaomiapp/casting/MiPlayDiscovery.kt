package com.radio.xiaomiapp.casting

import android.content.Context
import com.suitius.dlnacast.network.MiPlayMdnsDiscovery

/**
 * MiPlay 音箱发现：mDNS `_mi-connect._udp` / `_lyra-mdns._udp`。
 * 版本：0.1.7
 */
class MiPlayDiscovery(private val context: Context) {

    suspend fun discover(timeoutMillis: Long = 3000): List<CastDevice> =
        MiPlayMdnsDiscovery(context).discover(timeoutMillis).map { renderer ->
            CastDevice(
                id = "miplay:${renderer.host}",
                name = renderer.name,
                protocol = CastProtocol.MIPLAY,
                host = renderer.host,
                canPlay = true
            )
        }
}
