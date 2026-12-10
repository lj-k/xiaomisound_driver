package com.radio.xiaomiapp.sources

import com.radio.xiaomiapp.sources.providers.AifmProvider
import com.radio.xiaomiapp.sources.providers.Fm365Provider
import com.radio.xiaomiapp.sources.providers.IcecastProvider
import com.radio.xiaomiapp.sources.providers.PudoneProvider
import com.radio.xiaomiapp.sources.providers.RadioBrowserGlobalProvider
import com.radio.xiaomiapp.sources.providers.RadioBrowserProvider
import com.radio.xiaomiapp.sources.providers.RadioBunnyProvider
import com.radio.xiaomiapp.sources.providers.SomaFmProvider
import com.radio.xiaomiapp.sources.providers.WangRoyalProvider

/**
 * 站点适配器注册表
 * 版本：0.1.1
 */
class SiteProviderRegistry {

    val providers: List<StationProvider> = listOf(
        RadioBrowserProvider(),
        RadioBrowserGlobalProvider(),
        IcecastProvider(),
        SomaFmProvider(),
        WangRoyalProvider(),
        PudoneProvider(),
        RadioBunnyProvider(),
        Fm365Provider(),
        AifmProvider()
    )

    fun find(id: String): StationProvider? = providers.firstOrNull { it.id == id }
}
