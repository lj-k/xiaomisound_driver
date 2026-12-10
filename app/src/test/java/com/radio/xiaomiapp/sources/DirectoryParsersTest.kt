package com.radio.xiaomiapp.sources

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 目录解析单测（Icecast / SomaFM）
 * 版本：0.1.1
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
}
