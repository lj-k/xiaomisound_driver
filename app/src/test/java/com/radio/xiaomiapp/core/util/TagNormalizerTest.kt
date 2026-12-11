package com.radio.xiaomiapp.core.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 标签归一化单元测试（基于实际拉取的 Radio Browser 写法）
 * 0.1.8：新增外文风格归并、非中英文过滤与风格备注用例。
 * 0.2.0：未知风格不再返回“该风格的电台节目”兜底备注。
 * 版本：0.2.0
 */
class TagNormalizerTest {

    @Test
    fun country_mergesChineseAndEnglishAliases() {
        assertEquals("中国", TagNormalizer.country("China"))
        assertEquals("中国", TagNormalizer.country("中国"))
        assertEquals("美国", TagNormalizer.country("The United States Of America"))
        assertEquals("美国", TagNormalizer.country("United States"))
        assertEquals("美国", TagNormalizer.country("USA"))
        assertEquals("英国", TagNormalizer.country("The United Kingdom Of Great Britain And Northern Ireland"))
        assertEquals("英国", TagNormalizer.country("UK"))
        assertEquals("土耳其", TagNormalizer.country("Türkiye"))
        assertEquals("中国台湾", TagNormalizer.country("Taiwan, Republic Of China"))
        assertEquals("中国香港", TagNormalizer.country("Hong Kong"))
        assertEquals("Atlantis", TagNormalizer.country("Atlantis"))
    }

    @Test
    fun language_mergesVariantsAndSplitsMultiValue() {
        assertEquals(listOf("english"), TagNormalizer.languageTokens("english, american english"))
        assertEquals(listOf("chinese", "japanese"), TagNormalizer.languageTokens("chinese, japanese"))
        assertEquals(listOf("spanish"), TagNormalizer.languageTokens("español argentina"))
        assertEquals(listOf("spanish"), TagNormalizer.languageTokens("castellano. español"))
        assertEquals(listOf("portuguese"), TagNormalizer.languageTokens("brazilian portuguese"))
        assertEquals(listOf("arabic"), TagNormalizer.languageTokens("العربية"))
        assertEquals(listOf("russian"), TagNormalizer.languageTokens("язык: русский"))
        assertEquals(listOf("chinese"), TagNormalizer.languageTokens("中文"))
        assertTrue(TagNormalizer.languageTokens("unknown").isEmpty())
    }

    @Test
    fun genre_mergesAliasesAndDropsNoiseFromTags() {
        assertEquals(listOf("news", "talk"), TagNormalizer.genreTokens("news, talk", null))
        assertEquals(listOf("pop", "80s", "rock"), TagNormalizer.genreTokens("pop music", "80s, rock"))
        assertEquals(listOf("pop"), TagNormalizer.genreTokens("music", "pop"))
        assertEquals(listOf("news"), TagNormalizer.genreTokens("新闻", null))
        assertEquals(
            listOf("news"),
            TagNormalizer.genreTokens("music", "http://x, waynesboro, local news")
        )
        assertEquals("news", TagNormalizer.canonicalGenreValue("新闻"))
        assertEquals("chinese", TagNormalizer.canonicalLanguageValue("中文"))
    }

    @Test
    fun unknownGenreFromCategoryKeptButTagNoiseDropped() {
        assertEquals(listOf("实验音乐"), TagNormalizer.genreTokens("实验音乐", null))
        assertTrue(TagNormalizer.genreTokens(null, "某地电台, 123.4 fm").isEmpty())
    }

    @Test
    fun country_rejectsLanguageAndGenreWords() {
        assertEquals("中国", TagNormalizer.country("中国"))
        assertTrue(TagNormalizer.country("中文") == null)
        assertTrue(TagNormalizer.country("英语") == null)
        assertTrue(TagNormalizer.country("新闻") == null)
        assertTrue(TagNormalizer.country("english") == null)
        assertTrue(TagNormalizer.country("pop") == null)
    }

    @Test
    fun language_fixesTypoAndRareAliasesFromExport() {
        assertEquals(listOf("german"), TagNormalizer.languageTokens("gernan"))
        assertEquals(listOf("japanese"), TagNormalizer.languageTokens("japan"))
        assertEquals(listOf("japanese"), TagNormalizer.languageTokens("japones"))
        assertEquals(listOf("korean"), TagNormalizer.languageTokens("korea"))
        assertEquals(listOf("indonesian"), TagNormalizer.languageTokens("id"))
        assertEquals(listOf("portuguese"), TagNormalizer.languageTokens("pt-br"))
        assertEquals(listOf("hindi"), TagNormalizer.languageTokens("indian"))
        assertEquals(listOf("chinese"), TagNormalizer.languageTokens("中国"))
        assertEquals(listOf("russian"), TagNormalizer.languageTokens("язык: ру"))
        assertEquals(listOf("berber"), TagNormalizer.languageTokens("standard moroccan amazigh"))
        assertEquals(listOf("sindhi"), TagNormalizer.languageTokens("sindhi"))
    }

    @Test
    fun genre_normalizesExportCategoriesAndDropsJunk() {
        assertEquals(listOf("traffic"), TagNormalizer.genreTokens("交通", null))
        assertEquals(listOf("full service"), TagNormalizer.genreTokens("综合", null))
        assertEquals(listOf("tv"), TagNormalizer.genreTokens("tv", null))
        assertEquals(listOf("crosstalk"), TagNormalizer.genreTokens("crosstalk", null))
        assertTrue(TagNormalizer.genreTokens("128 kbit", null).isEmpty())
        assertTrue(TagNormalizer.genreTokens("5g智慧电台", null).isEmpty())
        assertTrue(TagNormalizer.genreTokens(null, "2 stations, 山东").isEmpty())
    }

    @Test
    fun genre_mergesForeignWritingsToCanonicalTokens() {
        assertEquals(listOf("pop"), TagNormalizer.genreTokens("поп", null))
        assertEquals(listOf("pop"), TagNormalizer.genreTokens("поп-музыка", null))
        assertEquals(listOf("oldies"), TagNormalizer.genreTokens("ретро", null))
        assertEquals(listOf("dance"), TagNormalizer.genreTokens("танцевальная музыка", null))
        assertEquals(listOf("full service"), TagNormalizer.genreTokens("все жанры даугавпилсской", null))
        assertEquals(listOf("religious"), TagNormalizer.genreTokens("اسلامي", null))
        assertEquals(listOf("religious"), TagNormalizer.genreTokens("القرآن", null))
        assertEquals(listOf("folk"), TagNormalizer.genreTokens("volksmusik schlager", null))
        assertEquals(listOf("religious"), TagNormalizer.genreTokens("worship", null))
        assertEquals(listOf("youth"), TagNormalizer.genreTokens("youth", null))
    }

    @Test
    fun genre_dropsForeignWritingWithoutAlias() {
        // 非中英文且无对应主词的写法不再进入风格列表
        assertTrue(TagNormalizer.genreTokens("гачи", null).isEmpty())
        assertEquals(listOf("pop"), TagNormalizer.genreTokens("поп, гачи", null))
        assertEquals("其他", DisplayLabels.genre("гачи"))
    }

    @Test
    fun genreNote_comesFromSynonymLibrary() {
        assertEquals("新闻资讯与实时播报", TagNormalizer.genreNote("news"))
        assertEquals("流行金曲与热门榜单", TagNormalizer.genreNote("pop"))
        assertEquals("面向青年听众的流行内容", TagNormalizer.genreNote("youth"))
        assertEquals("面向青年听众的流行内容", TagNormalizer.genreNote("Youth"))
        assertTrue(TagNormalizer.genreNote("гачи") == null)
        assertTrue(TagNormalizer.genreNote(null) == null)
        // 无备注的风格保持空着，不再返回通用废话
        assertTrue(TagNormalizer.genreNote("mambo") == null)
        assertEquals("青年", DisplayLabels.genre("youth"))
    }
}
