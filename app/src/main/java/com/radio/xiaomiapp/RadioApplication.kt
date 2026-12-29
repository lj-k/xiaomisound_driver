package com.radio.xiaomiapp

import android.app.Application
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.core.config.AutoUpdateManager
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.core.seed.SeedDataImporter
import com.radio.xiaomiapp.data.AppDatabase
import com.radio.xiaomiapp.data.repository.RadioStationRepository
import com.radio.xiaomiapp.data.repository.ScheduleRepository
import com.radio.xiaomiapp.data.repository.SpeakerRepository
import com.radio.xiaomiapp.player.OutputSelectionStore
import com.radio.xiaomiapp.player.PlaybackSessionStore
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.sources.SiteProviderRegistry
import com.radio.xiaomiapp.scheduler.ScheduleScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 应用入口与服务定位器
 * 0.2.0：启动后清理旧版本自动生成的电台介绍。
 * 版本：0.3.1
 */
class RadioApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var database: AppDatabase
        private set

    lateinit var stationRepository: RadioStationRepository
        private set

    lateinit var speakerRepository: SpeakerRepository
        private set

    lateinit var scheduleRepository: ScheduleRepository
        private set

    lateinit var providerRegistry: SiteProviderRegistry
        private set

    lateinit var scheduleScheduler: ScheduleScheduler
        private set

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.i("App", "启动 XiaomiRadio ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        // 环境快照：判断后续“定时不触发/无声”是否由系统限制引起
        AppLog.i("App", "[诊断] 环境=${com.radio.xiaomiapp.core.util.DeviceDiagnostics.snapshot(this)}")

        database = AppDatabase.get(this)
        stationRepository = RadioStationRepository(database.radioStationDao(), database.scheduleTaskDao())
        speakerRepository = SpeakerRepository(database.speakerDeviceDao())
        scheduleRepository = ScheduleRepository(database.scheduleTaskDao())
        providerRegistry = SiteProviderRegistry()
        scheduleScheduler = ScheduleScheduler(this, scheduleRepository)
        scheduleScheduler.rescheduleAllAsync()
        AutoUpdateManager(this).refreshIfDueAsync()

        // 内置电台导入 + 一次性去重整理，均在 IO 线程执行，不阻塞启动
        appScope.launch {
            runCatching {
                SeedDataImporter.ensureImported(this@RadioApplication, stationRepository)
                val prefs = getSharedPreferences("library_maintenance", MODE_PRIVATE)
                if (!prefs.getBoolean("description_cleanup_v1_done", false)) {
                    val cleared = stationRepository.clearGeneratedDescriptions()
                    prefs.edit().putBoolean("description_cleanup_v1_done", true).apply()
                    AppLog.i("App", "已清理自动生成的电台介绍 $cleared 条")
                }
                if (!prefs.getBoolean("v1_done", false)) {
                    stationRepository.maintainLibrary()
                    prefs.edit().putBoolean("v1_done", true).apply()
                }
            }.onFailure { AppLog.e("App", "内置电台初始化失败", it) }
        }

        restoreLastSession()
    }

    /** 恢复上一次播放的电台、输出矩阵、音量；恢复后为暂停态，等待用户继续 */
    private fun restoreLastSession() {
        appScope.launch {
            runCatching {
                val snapshot = PlaybackSessionStore.read(this@RadioApplication)
                if (snapshot.stationId <= 0 || snapshot.status == "IDLE") return@runCatching
                val station = stationRepository.getById(snapshot.stationId) ?: return@runCatching
                // 输出以现场选择为准，会话快照仅作兜底
                val targets = OutputSelectionStore.outputs(this@RadioApplication)
                    .ifEmpty { OutputTarget.decode(snapshot.outputsSpec) }
                    .ifEmpty { OutputTarget.single(null) }
                val devices = targets.mapNotNull { it.deviceId }
                    .distinct()
                    .mapNotNull { id -> speakerRepository.getById(id) }
                    .associateBy { it.id }
                val outputs = targets.map { target ->
                    val device = target.deviceId?.let { devices[it] }
                    val mode = when {
                        target.deviceId == null -> PlayerStateHolder.Mode.LOCAL
                        device?.supportsMiPlay == true -> PlayerStateHolder.Mode.MIPLAY
                        else -> PlayerStateHolder.Mode.SPEAKER
                    }
                    val name = when {
                        target.deviceId == null -> target.localRoute.label
                        device != null -> device.name
                        else -> "设备#${target.deviceId}"
                    }
                    PlayerStateHolder.OutputState(
                        deviceId = target.deviceId ?: -1L,
                        deviceName = name,
                        mode = mode,
                        channels = target.channels,
                        localRoute = target.localRoute
                    )
                }
                val modes = outputs.map { it.mode }.distinct()
                val restoredState = PlayerStateHolder.State(
                    stationId = station.id,
                    stationName = station.name,
                    stationSubtitle = listOfNotNull(
                        station.country,
                        station.language,
                        station.category
                    ).filter { it.isNotBlank() }.joinToString(" · "),
                    deviceId = outputs.firstOrNull { it.deviceId > 0 }?.deviceId ?: -1L,
                    deviceName = outputs.joinToString(" + ") { it.deviceName },
                    mode = if (modes.size == 1) modes.first() else PlayerStateHolder.Mode.MULTI,
                    status = PlayerStateHolder.Status.PAUSED,
                    volume = snapshot.volume,
                    outputs = outputs
                )
                // 若进程是被定时/小组件启动并已开始播放，不覆盖真实播放状态
                PlayerStateHolder.update { current ->
                    if (current.stationId > 0) current else restoredState
                }
                AppLog.i("App", "已恢复上次播放：${station.name}（暂停态）")
            }.onFailure { AppLog.w("App", "恢复上次播放失败：${it.message}") }
        }
    }
}
