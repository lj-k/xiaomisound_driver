package com.radio.xiaomiapp.sources

/**
 * 电台源适配器接口
 * 版本：0.1.0
 */
interface StationProvider {
    val id: String
    val displayName: String
    val description: String
    suspend fun fetch(): ProviderResult
}

data class StationDraft(
    val name: String,
    val streamUrl: String,
    val country: String? = null,
    val language: String? = null,
    val genre: String? = null,
    val tags: String? = null,
    val logoUrl: String? = null,
    val website: String? = null,
    val description: String? = null,
    val provider: String,
    val streamFormat: String? = null,
    val bitrate: Int = 0,
    val codec: String? = null
)

data class ProviderResult(
    val providerId: String,
    val providerName: String,
    val stations: List<StationDraft> = emptyList(),
    val success: Boolean = true,
    val message: String? = null
)
