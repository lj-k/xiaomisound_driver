package com.radio.xiaomiapp.sources

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 目录解析单测（Icecast / SomaFM）
 * 版本：0.1.2
 */
class DirectoryParsersTest {

    @Test
    fun parseIcecast_validEntriesOnly() {
        val xml = """
            <directory>
              <entry>
                <server_name>Jazz Radio</server_name>
                <listen_url>http://example.com/jazz.mp3</listen_url>
                <genre>jazz</genre>
                <bitrate>128</bitrate>
                <server_type>audio/mpeg</server_type>
              </entry>
              <entry>
                <server_name>No Url</server_name>
                <listen_url></listen_url>
                <genre>talk</genre>
              </entry>
            </directory>
        """.trimIndent()
        val list = DirectoryParsers.parseIcecast(xml)
        assertEquals(1, list.size)
        assertEquals("Jazz Radio", list[0].name)
        assertEquals("http://example.com/jazz.mp3", list[0].streamUrl)
        assertEquals("jazz", list[0].genre)
        assertEquals(128, list[0].bitrate)
        assertEquals("MP3", list[0].streamFormat)
    }

    @Test
    fun parseSomaFm_mapsChannel() {
        val json = """
            {"channels":[
              {"title":"Beat Blender","genre":"electronic","description":"chill",
               "image":"http://img/1.png","playlists":[{"url":"https://api.somafm.com/beatblender.pls"}]},
              {"title":"No Playlist","genre":"rock","playlists":[]}
            ]}
        """.trimIndent()
        val list = DirectoryParsers.parseSomaFm(json)
        assertEquals(1, list.size)
        assertEquals("Beat Blender", list[0].name)
        assertEquals("https://api.somafm.com/beatblender.pls", list[0].streamUrl)
        assertEquals("electronic", list[0].genre)
        assertEquals("english", list[0].language)
    }

    // ===== corner case（0.1.2）=====

    @Test
    fun parseIcecast_cdataAndNumericEntity_decoded() {
        val xml = """
            <entry>
              <server_name><![CDATA[Jazz & Soul]]></server_name>
              <listen_url>http://e/1.mp3</listen_url>
              <genre>A&#38;B</genre>
              <server_type>audio/aacp</server_type>
            </entry>
        """.trimIndent()
        val list = DirectoryParsers.parseIcecast(xml)
        assertEquals(1, list.size)
        assertEquals("Jazz & Soul", list[0].name)
        assertEquals("A&B", list[0].genre)
        assertEquals("AAC", list[0].streamFormat)
    }

    @Test
    fun parseIcecast_serverTypeMappingAndUnknown() {
        fun entry(type: String) = """
            <entry>
              <server_name>N</server_name>
              <listen_url>http://e/1.mp3</listen_url>
              <server_type>$type</server_type>
            </entry>
        """.trimIndent()
        assertEquals("OGG", DirectoryParsers.parseIcecast(entry("application/ogg"))[0].streamFormat)
        assertEquals("video/mp4", DirectoryParsers.parseIcecast(entry("video/mp4"))[0].streamFormat)
        assertEquals(null, DirectoryParsers.parseIcecast(entry(""))[0].streamFormat)
    }

    @Test
    fun parseIcecast_limitAndMissingName() {
        val xml = (1..3).joinToString("") { i ->
            "<entry><server_name>N$i</server_name><listen_url>http://e/$i.mp3</listen_url></entry>"
        } + "<entry><server_name></server_name><listen_url>http://e/x.mp3</listen_url></entry>"
        assertEquals(1, DirectoryParsers.parseIcecast(xml, limit = 1).size)
        assertEquals(3, DirectoryParsers.parseIcecast(xml, limit = 10).size)
        assertEquals(0, DirectoryParsers.parseIcecast("").size)
    }

    @Test
    fun parseSomaFm_invalidJsonAndNonHttpPlaylist() {
        assertEquals(0, DirectoryParsers.parseSomaFm("not-json").size)
        val json = """
            {"channels":[
              {"title":"A","genre":"rock","playlists":[{"url":"ftp://x"},{"url":"https://ok/1"}]},
              {"title":"B","genre":"","playlists":[{"url":"ftp://x"}]}
            ]}
        """.trimIndent()
        val list = DirectoryParsers.parseSomaFm(json)
        assertEquals(1, list.size)
        assertEquals("https://ok/1", list[0].streamUrl)
    }
}
