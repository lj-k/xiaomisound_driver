package com.radio.xiaomiapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.radio.xiaomiapp.data.dao.RadioStationDao
import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.dao.SpeakerDeviceDao
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.entity.SpeakerDevice

/**
 * 应用数据库（v6：定时备用输出）
 * 版本：0.4.11
 */
@Database(
    entities = [RadioStation::class, SpeakerDevice::class, ScheduleTask::class],
    version = 6,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun radioStationDao(): RadioStationDao
    abstract fun speakerDeviceDao(): SpeakerDeviceDao
    abstract fun scheduleTaskDao(): ScheduleTaskDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** 1→2：仅增量加列，不破坏 0.0.1 已有电台、设备与定时任务 */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DatabaseMigrations.SQL_1_2.forEach { db.execSQL(it) }
            }
        }

        /** 2→3：只加列，保留全部数据 */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DatabaseMigrations.SQL_2_3.forEach { db.execSQL(it) }
            }
        }

        /** 3→4：定时任务增加 outputsSpec，保留全部数据 */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DatabaseMigrations.SQL_3_4.forEach { db.execSQL(it) }
            }
        }

        /** 4→5：定时任务增加 fadeInSeconds，保留全部数据 */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DatabaseMigrations.SQL_4_5.forEach { db.execSQL(it) }
            }
        }

        /** 5→6：定时任务增加 backupOutputsSpec，保留全部数据 */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                DatabaseMigrations.SQL_5_6.forEach { db.execSQL(it) }
            }
        }

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "xiaomi_radio.db"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6
                    )
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
