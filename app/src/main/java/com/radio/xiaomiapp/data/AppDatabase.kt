package com.radio.xiaomiapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.radio.xiaomiapp.data.dao.RadioSourceDao
import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.dao.SpeakerDeviceDao
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.entity.SpeakerDevice

/**
 * 应用数据库 —— Room 抽象类。
 * 导出 schema 关闭以减小体积；使用破坏性迁移避免 v0.0.1 迭代期的迁移复杂度。
 */
@Database(
    entities = [
        RadioSource::class,
        SpeakerDevice::class,
        ScheduleTask::class
    ],
    version = 1,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun radioSourceDao(): RadioSourceDao
    abstract fun speakerDeviceDao(): SpeakerDeviceDao
    abstract fun scheduleTaskDao(): ScheduleTaskDao

    companion object {
        private const val DB_NAME = "xiaomi_radio.db"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase = INSTANCE ?: synchronized(this) {
            INSTANCE ?: buildDatabase(context.applicationContext).also { INSTANCE = it }
        }

        private fun buildDatabase(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME)
                .fallbackToDestructiveMigration()
                .allowMainThreadQueries() // 仅限调试，生产 ViewModel 层全部使用 suspend/Flow
                .build()
    }
}
