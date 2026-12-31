package com.radio.xiaomiapp.data

/**
 * 数据库迁移 SQL（供 Room 与 JVM 测试共用）
 * 版本：0.4.11
 */
object DatabaseMigrations {

    /** 1 → 2：增量加列、重复地址合并、定时引用重定向、索引 */
    val SQL_1_2: List<String> = listOf(
        "ALTER TABLE radio_sources ADD COLUMN tags TEXT",
        "ALTER TABLE radio_sources ADD COLUMN streamFormat TEXT",
        "ALTER TABLE radio_sources ADD COLUMN bitrate INTEGER NOT NULL DEFAULT 0",
        "ALTER TABLE radio_sources ADD COLUMN codec TEXT",
        "ALTER TABLE radio_sources ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0",

        "ALTER TABLE speaker_devices ADD COLUMN dlnaControlUrl TEXT",
        "ALTER TABLE speaker_devices ADD COLUMN dlnaRenderingControlUrl TEXT",
        "ALTER TABLE speaker_devices ADD COLUMN location TEXT",
        "ALTER TABLE speaker_devices ADD COLUMN udn TEXT",
        "ALTER TABLE speaker_devices ADD COLUMN capabilities TEXT",
        "ALTER TABLE speaker_devices ADD COLUMN lastSeenAt INTEGER",

        "ALTER TABLE schedule_tasks ADD COLUMN volume INTEGER NOT NULL DEFAULT 50",
        "ALTER TABLE schedule_tasks ADD COLUMN lastResult TEXT",
        "ALTER TABLE schedule_tasks ADD COLUMN lastRunAt INTEGER",

        // 收藏合并：重复行中任一收藏则保留行收藏
        """
        UPDATE radio_sources SET isFavorite = 1
        WHERE id IN (SELECT MIN(id) FROM radio_sources GROUP BY streamUrl)
          AND streamUrl IN (SELECT streamUrl FROM radio_sources WHERE isFavorite = 1)
        """.trimIndent(),
        // 最近播放取最大值
        """
        UPDATE radio_sources SET lastPlayedAt = (
            SELECT MAX(r.lastPlayedAt) FROM radio_sources r WHERE r.streamUrl = radio_sources.streamUrl
        )
        WHERE id IN (SELECT MIN(id) FROM radio_sources GROUP BY streamUrl)
        """.trimIndent(),
        // 定时任务引用重定向到保留行
        """
        UPDATE schedule_tasks SET sourceId = (
            SELECT MIN(r2.id) FROM radio_sources r2
            WHERE r2.streamUrl = (SELECT r1.streamUrl FROM radio_sources r1 WHERE r1.id = schedule_tasks.sourceId)
        )
        WHERE sourceId IN (
            SELECT id FROM radio_sources WHERE id NOT IN (SELECT MIN(id) FROM radio_sources GROUP BY streamUrl)
        )
        """.trimIndent(),
        "DELETE FROM radio_sources WHERE id NOT IN (SELECT MIN(id) FROM radio_sources GROUP BY streamUrl)",

        "CREATE UNIQUE INDEX IF NOT EXISTS index_radio_sources_streamUrl ON radio_sources(streamUrl)",
        "CREATE INDEX IF NOT EXISTS index_radio_sources_country ON radio_sources(country)",
        "CREATE INDEX IF NOT EXISTS index_radio_sources_language ON radio_sources(language)",
        "CREATE INDEX IF NOT EXISTS index_radio_sources_source ON radio_sources(source)",
        "CREATE UNIQUE INDEX IF NOT EXISTS index_speaker_devices_udn ON speaker_devices(udn)"
    )

    /** 2 → 3：定时预缓冲分钟数与电台节目单 URL */
    val SQL_2_3: List<String> = listOf(
        "ALTER TABLE schedule_tasks ADD COLUMN preloadMinutes INTEGER NOT NULL DEFAULT 2",
        "ALTER TABLE radio_sources ADD COLUMN programUrl TEXT"
    )

    /** 3 → 4：定时任务多输出设备与声道 */
    val SQL_3_4: List<String> = listOf(
        "ALTER TABLE schedule_tasks ADD COLUMN outputsSpec TEXT"
    )

    /** 4 → 5：定时任务音量渐进秒数（默认 0 表示关闭） */
    val SQL_4_5: List<String> = listOf(
        "ALTER TABLE schedule_tasks ADD COLUMN fadeInSeconds INTEGER NOT NULL DEFAULT 0"
    )

    /** 5 → 6：定时任务备用输出（NULL 表示不启用） */
    val SQL_5_6: List<String> = listOf(
        "ALTER TABLE schedule_tasks ADD COLUMN backupOutputsSpec TEXT"
    )
}
