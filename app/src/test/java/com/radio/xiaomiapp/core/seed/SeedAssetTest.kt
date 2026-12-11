package com.radio.xiaomiapp.core.seed

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.zip.GZIPInputStream

/**
 * 内置种子资源校验：介绍只能是真实内容，不能带旧版自动生成的固定废话。
 * 版本：0.01
 */
class SeedAssetTest {

    private val generatedTail = "可在本应用中直接收听；实际节目以电台播出为准。"

    @Test
    fun seedAsset_hasNoGeneratedFillerDescriptions() {
        val file = File("src/main/assets/seed_stations.json.gz")
        assertTrue("缺少内置种子资源：${file.absolutePath}", file.exists())

        val payload = GZIPInputStream(file.inputStream()).bufferedReader(Charsets.UTF_8).use {
            JSONObject(it.readText())
        }
        assertEquals(2, payload.optInt("version"))

        val stations = payload.getJSONArray("stations")
        var withDescription = 0
        for (index in 0 until stations.length()) {
            val description = stations.getJSONObject(index).optString("description")
            assertFalse(
                "内置种子仍含自动生成的废话介绍：$description",
                description.endsWith(generatedTail)
            )
            if (description.isNotBlank()) withDescription++
        }
        // SomaFM 等真实频道简介应保留
        assertEquals(51, withDescription)
    }
}
