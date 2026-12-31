package com.radio.xiaomiapp.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.sql.DriverManager

/**
 * Room 迁移 SQL 的 JVM 验证（SQLite JDBC）
 * 版本：0.4.0
 */
class DatabaseMigrationTest {

    private fun createV1(conn: java.sql.Connection) {
        conn.createStatement().use { st ->
            st.execute(
                """
                CREATE TABLE radio_sources (
                  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                  name TEXT NOT NULL,
                  streamUrl TEXT NOT NULL,
                  description TEXT,
                  website TEXT,
                  iconUrl TEXT,
                  category TEXT,
                  language TEXT,
                  country TEXT,
                  source TEXT NOT NULL,
                  isFavorite INTEGER NOT NULL,
                  connectionStatus TEXT NOT NULL,
                  lastCheckedAt INTEGER,
                  lastPlayedAt INTEGER,
                  createdAt INTEGER NOT NULL,
                  updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            st.execute(
                """
                CREATE TABLE speaker_devices (
                  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                  name TEXT NOT NULL,
                  model TEXT,
                  ipAddress TEXT NOT NULL,
                  port INTEGER NOT NULL,
                  token TEXT NOT NULL,
                  macAddress TEXT,
                  isOnline INTEGER NOT NULL,
                  isDefault INTEGER NOT NULL,
                  discoveredBy TEXT NOT NULL,
                  note TEXT,
                  createdAt INTEGER NOT NULL,
                  lastConnectedAt INTEGER
                )
                """.trimIndent()
            )
            st.execute(
                """
                CREATE TABLE schedule_tasks (
                  id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                  name TEXT NOT NULL,
                  sourceId INTEGER NOT NULL,
                  speakerId INTEGER,
                  startTime TEXT NOT NULL,
                  stopTime TEXT NOT NULL,
                  repeatMode TEXT NOT NULL,
                  customDays INTEGER NOT NULL,
                  isEnabled INTEGER NOT NULL,
                  createdAt INTEGER NOT NULL,
                  updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            st.execute(
                "INSERT INTO radio_sources (id,name,streamUrl,source,isFavorite,connectionStatus,createdAt,updatedAt,lastPlayedAt) " +
                    "VALUES (1,'A','http://a/1.mp3','manual',0,'UNTESTED',1,1,NULL)"
            )
            st.execute(
                "INSERT INTO radio_sources (id,name,streamUrl,source,isFavorite,connectionStatus,createdAt,updatedAt,lastPlayedAt) " +
                    "VALUES (2,'A2','http://a/1.mp3','manual',1,'UNTESTED',1,1,2000)"
            )
            st.execute(
                "INSERT INTO radio_sources (id,name,streamUrl,source,isFavorite,connectionStatus,createdAt,updatedAt,lastPlayedAt) " +
                    "VALUES (3,'B','http://a/2.mp3','manual',0,'UNTESTED',1,1,NULL)"
            )
            st.execute(
                "INSERT INTO schedule_tasks (id,name,sourceId,startTime,stopTime,repeatMode,customDays,isEnabled,createdAt,updatedAt) " +
                    "VALUES (1,'task',2,'08:00','09:00','DAILY',0,1,1,1)"
            )
        }
    }

    @Test
    fun migration_dedupesAndKeepsFavoriteAndRepointsSchedule() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1(conn)
            conn.createStatement().use { st ->
                DatabaseMigrations.SQL_1_2.forEach { sql -> st.execute(sql) }
            }

            conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM radio_sources").use { rs ->
                    rs.next()
                    assertEquals(2, rs.getInt(1))
                }
                st.executeQuery("SELECT isFavorite, lastPlayedAt, bitrate, playCount, tags FROM radio_sources WHERE id = 1")
                    .use { rs ->
                        rs.next()
                        assertEquals(1, rs.getInt("isFavorite"))
                        assertEquals(2000L, rs.getLong("lastPlayedAt"))
                        assertEquals(0, rs.getInt("bitrate"))
                        assertEquals(0, rs.getInt("playCount"))
                        assertEquals(null, rs.getString("tags"))
                    }
                st.executeQuery("SELECT sourceId FROM schedule_tasks WHERE id = 1").use { rs ->
                    rs.next()
                    assertEquals(1L, rs.getLong(1))
                }
                st.executeQuery("SELECT volume, lastResult FROM schedule_tasks WHERE id = 1").use { rs ->
                    rs.next()
                    assertEquals(50, rs.getInt("volume"))
                    assertEquals(null, rs.getString("lastResult"))
                }
                st.executeQuery(
                    "SELECT COUNT(*) FROM sqlite_master WHERE type='index' AND name='index_radio_sources_streamUrl'"
                ).use { rs ->
                    rs.next()
                    assertTrue(rs.getInt(1) > 0)
                }
            }
        }
    }

    @Test
    fun migration_keepsSpeakerDeviceAndNullNewColumns() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1(conn)
            conn.createStatement().use { st ->
                st.execute(
                    "INSERT INTO speaker_devices (id,name,ipAddress,port,token,isOnline,isDefault,discoveredBy,createdAt) " +
                        "VALUES (1,'小爱音箱','192.168.1.5',54321,'',1,1,'manual',1)"
                )
                DatabaseMigrations.SQL_1_2.forEach { sql -> st.execute(sql) }
            }
            conn.createStatement().use { st ->
                st.executeQuery("SELECT name, dlnaControlUrl, udn, lastSeenAt FROM speaker_devices WHERE id=1")
                    .use { rs ->
                        rs.next()
                        assertEquals("小爱音箱", rs.getString("name"))
                        assertEquals(null, rs.getString("dlnaControlUrl"))
                        assertEquals(null, rs.getString("udn"))
                        assertEquals(0L, rs.getLong("lastSeenAt"))
                    }
            }
        }
    }

    @Test
    fun migration_3_to_4_addsOutputsSpec() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE schedule_tasks (
                      id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                      name TEXT NOT NULL,
                      sourceId INTEGER NOT NULL,
                      speakerId INTEGER,
                      startTime TEXT NOT NULL,
                      stopTime TEXT NOT NULL,
                      repeatMode TEXT NOT NULL,
                      customDays INTEGER NOT NULL,
                      isEnabled INTEGER NOT NULL,
                      createdAt INTEGER NOT NULL,
                      updatedAt INTEGER NOT NULL,
                      volume INTEGER NOT NULL DEFAULT 50,
                      lastResult TEXT,
                      lastRunAt INTEGER,
                      preloadMinutes INTEGER NOT NULL DEFAULT 2
                    )
                    """.trimIndent()
                )
                st.execute(
                    "INSERT INTO schedule_tasks (id,name,sourceId,startTime,stopTime,repeatMode,customDays,isEnabled,createdAt,updatedAt) " +
                        "VALUES (1,'task',2,'08:00','09:00','DAILY',0,1,1,1)"
                )
                DatabaseMigrations.SQL_3_4.forEach { sql -> st.execute(sql) }
            }
            conn.createStatement().use { st ->
                st.executeQuery("SELECT outputsSpec FROM schedule_tasks WHERE id=1").use { rs ->
                    rs.next()
                    assertEquals(null, rs.getString(1))
                }
            }
        }
    }

    @Test
    fun migration_4_to_5_addsFadeInSeconds() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE schedule_tasks (
                      id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                      name TEXT NOT NULL,
                      sourceId INTEGER NOT NULL,
                      speakerId INTEGER,
                      startTime TEXT NOT NULL,
                      stopTime TEXT NOT NULL,
                      repeatMode TEXT NOT NULL,
                      customDays INTEGER NOT NULL,
                      isEnabled INTEGER NOT NULL,
                      createdAt INTEGER NOT NULL,
                      updatedAt INTEGER NOT NULL,
                      volume INTEGER NOT NULL DEFAULT 50,
                      lastResult TEXT,
                      lastRunAt INTEGER,
                      preloadMinutes INTEGER NOT NULL DEFAULT 2,
                      outputsSpec TEXT
                    )
                    """.trimIndent()
                )
                st.execute(
                    "INSERT INTO schedule_tasks (id,name,sourceId,startTime,stopTime,repeatMode,customDays,isEnabled,createdAt,updatedAt) " +
                        "VALUES (1,'task',2,'08:00','09:00','DAILY',0,1,1,1)"
                )
                DatabaseMigrations.SQL_4_5.forEach { sql -> st.execute(sql) }
            }
            conn.createStatement().use { st ->
                st.executeQuery("SELECT fadeInSeconds FROM schedule_tasks WHERE id=1").use { rs ->
                    rs.next()
                    assertEquals(0, rs.getInt(1))
                }
            }
        }
    }

    @Test
    fun migration_5_to_6_addsBackupOutputsSpec() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            conn.createStatement().use { st ->
                st.execute(
                    """
                    CREATE TABLE schedule_tasks (
                      id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                      name TEXT NOT NULL,
                      sourceId INTEGER NOT NULL,
                      speakerId INTEGER,
                      startTime TEXT NOT NULL,
                      stopTime TEXT NOT NULL,
                      repeatMode TEXT NOT NULL,
                      customDays INTEGER NOT NULL,
                      isEnabled INTEGER NOT NULL,
                      createdAt INTEGER NOT NULL,
                      updatedAt INTEGER NOT NULL,
                      volume INTEGER NOT NULL DEFAULT 50,
                      lastResult TEXT,
                      lastRunAt INTEGER,
                      preloadMinutes INTEGER NOT NULL DEFAULT 2,
                      outputsSpec TEXT,
                      fadeInSeconds INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                st.execute(
                    "INSERT INTO schedule_tasks (id,name,sourceId,startTime,stopTime,repeatMode,customDays,isEnabled," +
                        "createdAt,updatedAt,volume,lastResult,lastRunAt,preloadMinutes,outputsSpec,fadeInSeconds) " +
                        "VALUES (1,'task',2,'08:00','09:00','DAILY',0,1,1,1,66,'ok',1700000000000,5,'9:left',30)"
                )
                DatabaseMigrations.SQL_5_6.forEach { sql -> st.execute(sql) }
            }
            conn.createStatement().use { st ->
                st.executeQuery(
                    "SELECT backupOutputsSpec, outputsSpec, fadeInSeconds, volume, preloadMinutes, lastResult " +
                        "FROM schedule_tasks WHERE id=1"
                ).use { rs ->
                    rs.next()
                    // 老任务的备用输出为 NULL（未配置），其余列逐列不变
                    assertEquals(null, rs.getString("backupOutputsSpec"))
                    assertEquals("9:left", rs.getString("outputsSpec"))
                    assertEquals(30, rs.getInt("fadeInSeconds"))
                    assertEquals(66, rs.getInt("volume"))
                    assertEquals(5, rs.getInt("preloadMinutes"))
                    assertEquals("ok", rs.getString("lastResult"))
                }
            }
        }
    }

    @Test
    fun migration_urlCaseDiff_notMerged() {
        DriverManager.getConnection("jdbc:sqlite::memory:").use { conn ->
            createV1(conn)
            conn.createStatement().use { st ->
                st.execute("DELETE FROM radio_sources")
                st.execute(
                    "INSERT INTO radio_sources (id,name,streamUrl,source,isFavorite,connectionStatus,createdAt,updatedAt) " +
                        "VALUES (10,'小写','http://a/1.mp3','manual',0,'UNTESTED',1,1)"
                )
                st.execute(
                    "INSERT INTO radio_sources (id,name,streamUrl,source,isFavorite,connectionStatus,createdAt,updatedAt) " +
                        "VALUES (11,'大写','HTTP://A/1.MP3','manual',0,'UNTESTED',1,1)"
                )
                DatabaseMigrations.SQL_1_2.forEach { sql -> st.execute(sql) }
            }
            conn.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM radio_sources").use { rs ->
                    rs.next()
                    assertEquals(2, rs.getInt(1))
                }
            }
        }
    }
}
