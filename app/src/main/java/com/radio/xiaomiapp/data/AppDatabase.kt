package com.radio.xiaomiapp.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import com.radio.xiaomiapp.data.dao.RadioSourceDao
import com.radio.xiaomiapp.data.dao.ScheduleTaskDao
import com.radio.xiaomiapp.data.dao.SpeakerDeviceDao
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.data.entity.ScheduleTask
import com.radio.xiaomiapp.data.entity.SpeakerDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * 应用数据库
 * version: 0.0.1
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
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "xiaomi_radio.db"
                )
                    .fallbackToDestructiveMigration()
                    .addCallback(DatabaseCallback())
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }

    private class DatabaseCallback : RoomDatabase.Callback() {
        override fun onCreate(db: SupportSQLiteDatabase) {
            super.onCreate(db)
            // 数据库创建时初始化默认数据
            CoroutineScope(Dispatchers.IO).launch {
                // 可以在这里添加一些默认收音机源
            }
        }
    }
}
