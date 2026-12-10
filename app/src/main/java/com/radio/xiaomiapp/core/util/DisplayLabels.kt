package com.radio.xiaomiapp.core.util

/**
 * 展示名称映射（筛选下拉与列表共用）
 * 版本：0.1.1
 */
object DisplayLabels {

    fun provider(id: String): String = when (id) {
        "manual" -> "手动"
        "radio_browser" -> "Radio Browser 中文"
        "radio_browser_global" -> "Radio Browser 全球"
        "wangroyal" -> "华语（WangRoyal）"
        "pudone" -> "全球热门（Pudone）"
        "radiobunny" -> "RadioBunny"
        "fm365" -> "FM365 中国"
        "aifm" -> "AiFM"
        "icecast" -> "Icecast 目录"
        "somafm" -> "SomaFM"
        else -> id
    }

    fun language(token: String): String = when (token.lowercase()) {
        "chinese" -> "中文"
        "cantonese" -> "粤语"
        "english" -> "英语"
        "japanese" -> "日语"
        "korean" -> "韩语"
        "spanish" -> "西班牙语"
        "french" -> "法语"
        "german" -> "德语"
        "russian" -> "俄语"
        "portuguese" -> "葡萄牙语"
        "arabic" -> "阿拉伯语"
        "hindi" -> "印地语"
        "italian" -> "意大利语"
        "turkish" -> "土耳其语"
        "dutch" -> "荷兰语"
        "polish" -> "波兰语"
        "thai" -> "泰语"
        "vietnamese" -> "越南语"
        "indonesian" -> "印尼语"
        "malay" -> "马来语"
        else -> token
    }

    fun genre(token: String): String = when (token.lowercase()) {
        "news" -> "新闻"
        "talk" -> "谈话"
        "music" -> "音乐"
        "jazz" -> "爵士"
        "classical" -> "古典"
        "rock" -> "摇滚"
        "pop" -> "流行"
        "dance" -> "舞曲"
        "electronic" -> "电子"
        "sports" -> "体育"
        "oldies" -> "怀旧"
        "folk" -> "民谣"
        "country" -> "乡村"
        "hip hop" -> "嘻哈"
        "ambient" -> "氛围"
        "chillout" -> "放松"
        else -> token
    }

    fun stationLanguage(raw: String?): String {
        val tokens = StationFacets.splitTokens(raw)
        return if (tokens.isEmpty()) "" else tokens.joinToString(" / ") { language(it) }
    }
}
