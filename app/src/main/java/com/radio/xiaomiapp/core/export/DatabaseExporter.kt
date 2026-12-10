package com.radio.xiaomiapp.core.export

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.util.DownloadStore
import com.radio.xiaomiapp.core.util.TagNormalizer
import com.radio.xiaomiapp.data.entity.RadioStation
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 导出音频源、标签与连通性结果为 SQLite 数据库文件。
 * 版本：0.1.4
 */
object DatabaseExporter {

    private const val TAG = "DatabaseExporter"

    data class Result(val path: String?, val stationCount: Int)

    suspend fun export(
        context: Context,
        stations: List<RadioStation>,
        appVersion: String
    ): Result {
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val cacheDir = File(context.cacheDir, "export").apply { mkdirs() }
        val dbFile = File(cacheDir, "xiaomiradio-$stamp.db")
        if (dbFile.exists()) dbFile.delete()

        runCatching {
            SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
                createSchema(db)
                db.beginTransaction()
                try {
                    insertStations(db, stations)
                    insertMeta(db, stations.size, appVersion)
                    db.setTransactionSuccessful()
                } finally {
                    db.endTransaction()
                }
                db.version = 1
            }
        }.onFailure {
            AppLog.e(TAG, "生成导出数据库失败", it)
            runCatching { dbFile.delete() }
            return Result(null, stations.size)
        }

        val path = DownloadStore.save(
            context,
            "xiaomiradio-export-$stamp.db",
            "application/x-sqlite3"
        ) { output ->
            dbFile.inputStream().use { it.copyTo(output) }
        }
        runCatching { dbFile.delete() }
        AppLog.i(TAG, "导出数据库 ${stations.size} 条，path=$path")
        return Result(path, stations.size)
    }

    private fun createSchema(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE stations(
              id INTEGER PRIMARY KEY,
              name TEXT,
              stream_url TEXT,
              country TEXT,
              language TEXT,
              category TEXT,
              tags TEXT,
              source TEXT,
              is_favorite INTEGER,
              connection_status TEXT,
              last_checked_at INTEGER,
              last_played_at INTEGER,
              bitrate INTEGER,
              codec TEXT,
              stream_format TEXT,
              website TEXT,
              icon_url TEXT,
              description TEXT,
              created_at INTEGER,
              updated_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE station_tags(
              station_id INTEGER NOT NULL,
              kind TEXT NOT NULL,
              value TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE connectivity_results(
              station_id INTEGER NOT NULL,
              name TEXT,
              stream_url TEXT,
              connection_status TEXT,
              last_checked_at INTEGER
            )
            """.trimIndent()
        )
        db.execSQL("CREATE TABLE meta(key TEXT PRIMARY KEY, value TEXT)")
        db.execSQL("CREATE INDEX idx_tags_station ON station_tags(station_id)")
        db.execSQL("CREATE INDEX idx_tags_value ON station_tags(kind, value)")
        db.execSQL("CREATE INDEX idx_conn_status ON connectivity_results(connection_status)")
    }

    private fun insertStations(db: SQLiteDatabase, stations: List<RadioStation>) {
        val stationStmt = db.compileStatement(
            "INSERT INTO stations(id,name,stream_url,country,language,category,tags,source,is_favorite," +
                "connection_status,last_checked_at,last_played_at,bitrate,codec,stream_format,website," +
                "icon_url,description,created_at,updated_at) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
        )
        val tagStmt = db.compileStatement("INSERT INTO station_tags(station_id,kind,value) VALUES(?,?,?)")
        val connStmt = db.compileStatement(
            "INSERT INTO connectivity_results(station_id,name,stream_url,connection_status,last_checked_at) VALUES(?,?,?,?,?)"
        )

        stations.forEach { s ->
            stationStmt.clearBindings()
            stationStmt.bindLong(1, s.id)
            stationStmt.bindString(2, s.name)
            stationStmt.bindString(3, s.streamUrl)
            bindStringOrNull(stationStmt, 4, s.country)
            bindStringOrNull(stationStmt, 5, s.language)
            bindStringOrNull(stationStmt, 6, s.category)
            bindStringOrNull(stationStmt, 7, s.tags)
            stationStmt.bindString(8, s.source)
            stationStmt.bindLong(9, if (s.isFavorite) 1 else 0)
            stationStmt.bindString(10, s.connectionStatus)
            bindLongOrNull(stationStmt, 11, s.lastCheckedAt)
            bindLongOrNull(stationStmt, 12, s.lastPlayedAt)
            stationStmt.bindLong(13, s.bitrate.toLong())
            bindStringOrNull(stationStmt, 14, s.codec)
            bindStringOrNull(stationStmt, 15, s.streamFormat)
            bindStringOrNull(stationStmt, 16, s.website)
            bindStringOrNull(stationStmt, 17, s.iconUrl)
            bindStringOrNull(stationStmt, 18, s.description)
            stationStmt.bindLong(19, s.createdAt)
            stationStmt.bindLong(20, s.updatedAt)
            stationStmt.executeInsert()

            fun tag(kind: String, value: String) {
                tagStmt.clearBindings()
                tagStmt.bindLong(1, s.id)
                tagStmt.bindString(2, kind)
                tagStmt.bindString(3, value)
                tagStmt.executeInsert()
            }
            TagNormalizer.country(s.country)?.let { tag("country", it) }
            TagNormalizer.languageTokens(s.language).forEach { tag("language", it) }
            TagNormalizer.genreTokens(s.category, s.tags).forEach { tag("genre", it) }
            TagNormalizer.splitTokens(s.tags).forEach { tag("tag", it) }

            connStmt.clearBindings()
            connStmt.bindLong(1, s.id)
            connStmt.bindString(2, s.name)
            connStmt.bindString(3, s.streamUrl)
            connStmt.bindString(4, s.connectionStatus)
            bindLongOrNull(connStmt, 5, s.lastCheckedAt)
            connStmt.executeInsert()
        }
    }

    private fun insertMeta(db: SQLiteDatabase, count: Int, appVersion: String) {
        val stmt = db.compileStatement("INSERT INTO meta(key,value) VALUES(?,?)")
        fun put(key: String, value: String) {
            stmt.clearBindings()
            stmt.bindString(1, key)
            stmt.bindString(2, value)
            stmt.executeInsert()
        }
        put("app_version", appVersion)
        put("exported_at", SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date()))
        put("station_count", count.toString())
        put("schema", "1")
    }

    private fun bindStringOrNull(stmt: android.database.sqlite.SQLiteStatement, index: Int, value: String?) {
        if (value == null) stmt.bindNull(index) else stmt.bindString(index, value)
    }

    private fun bindLongOrNull(stmt: android.database.sqlite.SQLiteStatement, index: Int, value: Long?) {
        if (value == null) stmt.bindNull(index) else stmt.bindLong(index, value)
    }
}
