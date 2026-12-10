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
 * 应用数据库（v2：兼容 0.0.1 数据）
 * 版本：0.1.0
 */
@Database(
    entities = [RadioStation::class, SpeakerDevice::class, ScheduleTask::class],
    version = 2,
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

        fun get(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "xiaomi_radio.db"
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
