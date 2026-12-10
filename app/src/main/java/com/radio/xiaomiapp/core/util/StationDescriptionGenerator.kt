package com.radio.xiaomiapp.core.util

import com.radio.xiaomiapp.data.entity.RadioStation

/**
 * 电台介绍文本生成：优先使用已存在的 description；缺失时按国家/语言/风格/码率拼一段说明。
 * 内置数据库在打包阶段已生成介绍；在线新增电台在入库时用本生成器补齐。
 * 版本：0.1.5
 */
object StationDescriptionGenerator {

    fun generate(station: RadioStation): String? = generate(
        name = station.name,
        country = station.country,
        language = station.language,
        category = station.category,
        tags = station.tags,
        bitrate = station.bitrate,
        codec = station.codec
    )

    fun generate(
        name: String,
        country: String?,
        language: String?,
        category: String?,
        tags: String?,
        bitrate: Int,
        codec: String?
    ): String? {
        if (name.isBlank()) return null
        val countryLabel = TagNormalizer.country(country)?.takeIf { it.isNotBlank() }
        val languages = TagNormalizer.languageTokens(language)
            .take(3)
            .map { DisplayLabels.language(it) }
            .filter { it.isNotBlank() }
        val genres = TagNormalizer.genreTokens(category, tags)
            .filter { it != "music" }
            .take(3)
            .map { DisplayLabels.genre(it) }
            .filter { it.isNotBlank() }

        val head = buildString {
            append("《").append(name).append("》")
            if (countryLabel != null) append("是来自").append(countryLabel).append("的") else append("是一档")
            if (genres.isNotEmpty()) append(genres.joinToString("、")).append("类")
            append("网络电台")
        }
        val parts = mutableListOf(head)
        if (languages.isNotEmpty()) parts += "主要使用${languages.joinToString("、")}播出"
        if (bitrate > 0) parts += "直播码率约${bitrate} kbps"
        else if (!codec.isNullOrBlank() && !codec.equals("UNKNOWN", true)) {
            parts += "采用${codec.uppercase()}编码直播"
        }
        return parts.joinToString("，") + "。可在本应用中直接收听；实际节目以电台播出为准。"
    }
}
