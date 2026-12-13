package com.radio.xiaomiapp.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.RadioApplication
import com.radio.xiaomiapp.core.log.AppLog
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.databinding.ActivityMainBinding
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.ui.logs.LogsActivity
import com.radio.xiaomiapp.ui.output.OutputFragment
import com.radio.xiaomiapp.ui.player.PlayerFragment
import com.radio.xiaomiapp.ui.schedule.ScheduleFragment
import com.radio.xiaomiapp.ui.sources.SourcesFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面：单 Activity + 三个标签页
 * 版本：0.3.1
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG_SOURCES = "tab_sources"
        private const val TAG_PLAYER = "tab_player"
        private const val TAG_SCHEDULE = "tab_schedule"
        private const val TAG_OUTPUT = "tab_output"
        private const val MENU_CANCEL_PICK = 99001
        private const val REQ_NOTIFICATION = 1001

        const val EXTRA_OPEN_TAB = "open_tab"
        const val EXTRA_NEW_SCHEDULE = "new_schedule"
        const val TAB_SOURCES = "sources"
        const val TAB_PLAYER = "player"
        const val TAB_SCHEDULE = "schedule"

        private const val STATE_ACTIVE_TAB = "state_active_tab"
        private const val STATE_PICK_MODE = "state_pick_mode"
        private const val REQ_DISCOVERY = 1002
    }

    enum class Tab { SOURCES, PLAYER, SCHEDULE, OUTPUT }

    private lateinit var binding: ActivityMainBinding
    private var activeTab = Tab.SOURCES
    private var pickMode = false
    private var autoScanStarted = false

    private val app: RadioApplication get() = application as RadioApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        applyInsets()
        ensureFragments()
        setupBottomNavigation()

        val restoredTab = savedInstanceState?.getString(STATE_ACTIVE_TAB)
            ?.let { name -> runCatching { Tab.valueOf(name) }.getOrNull() }
        val hasTabIntent = intent?.hasExtra(EXTRA_OPEN_TAB) == true
        val target = if (hasTabIntent) tabFromIntent(intent) else (restoredTab ?: Tab.SOURCES)
        pickMode = savedInstanceState?.getBoolean(STATE_PICK_MODE) ?: false
        showTab(target, force = true)
        if (pickMode) applyPickUi()
        consumeNewScheduleIntent(intent)
        requestNotificationPermission()
        requestDiscoveryPermissions()
        maybeAutoScan()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_DISCOVERY) maybeAutoScan()
    }

    /** 首次启动且没有任何已保存音箱时自动扫描一次 */
    private fun maybeAutoScan() {
        if (autoScanStarted) return
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        }
        if (!granted) return
        lifecycleScope.launch {
            val count = withContext(Dispatchers.IO) { app.speakerRepository.count() }
            if (count == 0 && !autoScanStarted) {
                autoScanStarted = true
                AppLog.i("MainActivity", "首次启动，自动扫描局域网音箱")
                androidx.lifecycle.ViewModelProvider(this@MainActivity)[PlayerViewModel::class.java].scan()
            }
        }
    }

    private fun requestDiscoveryPermissions() {
        val needed = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.NEARBY_WIFI_DEVICES
            }
        } else {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) !=
                PackageManager.PERMISSION_GRANTED
            ) {
                needed += Manifest.permission.ACCESS_FINE_LOCATION
            }
        }
        if (needed.isNotEmpty()) {
            requestPermissions(needed.toTypedArray(), REQ_DISCOVERY)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_ACTIVE_TAB, activeTab.name)
        outState.putBoolean(STATE_PICK_MODE, pickMode)
        super.onSaveInstanceState(outState)
    }

    private fun tabFromIntent(intent: Intent?): Tab = when (intent?.getStringExtra(EXTRA_OPEN_TAB)) {
        TAB_PLAYER -> Tab.PLAYER
        TAB_SCHEDULE -> Tab.SCHEDULE
        else -> Tab.SOURCES
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val hasTabIntent = intent.hasExtra(EXTRA_OPEN_TAB)
        val tab = tabFromIntent(intent)
        if (hasTabIntent && (!pickMode || tab == Tab.SOURCES)) {
            showTab(tab)
        }
        consumeNewScheduleIntent(intent)
    }

    /** 小组件“定时”入口：打开定时页并弹出预填的新建窗口 */
    private fun consumeNewScheduleIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(EXTRA_NEW_SCHEDULE, false) != true) return
        intent.removeExtra(EXTRA_NEW_SCHEDULE)
        window.decorView.post {
            if (isFinishing || isDestroyed) return@post
            showTab(Tab.SCHEDULE, force = true)
            scheduleFragment().openEditor(null, null)
        }
    }

    private fun applyInsets() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val cutout = insets.getInsets(WindowInsetsCompat.Type.displayCutout())
            // 键盘不参与布局：底栏/内容不因 IME 上移，避免搜索时三个标签跳动
            binding.root.updatePadding(left = cutout.left, right = cutout.right)
            // Insets 加在 AppBarLayout 上，避免压缩 Toolbar 内部标题高度
            binding.appBar.updatePadding(top = bars.top)
            binding.bottomNavigation.updatePadding(bottom = bars.bottom)
            insets
        }
    }

    private fun ensureFragments() {
        val fm = supportFragmentManager
        if (fm.findFragmentByTag(TAG_SOURCES) == null) {
            val sources = SourcesFragment()
            val player = PlayerFragment()
            val schedule = ScheduleFragment()
            val output = OutputFragment()
            fm.beginTransaction()
                .add(R.id.fragment_container, sources, TAG_SOURCES)
                .add(R.id.fragment_container, player, TAG_PLAYER)
                .add(R.id.fragment_container, schedule, TAG_SCHEDULE)
                .add(R.id.fragment_container, output, TAG_OUTPUT)
                .hide(player)
                .hide(schedule)
                .hide(output)
                .commitNow()
        }
    }

    private fun setupBottomNavigation() {
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val tab = when (item.itemId) {
                R.id.nav_sources -> Tab.SOURCES
                R.id.nav_player -> Tab.PLAYER
                R.id.nav_schedule -> Tab.SCHEDULE
                R.id.nav_output -> Tab.OUTPUT
                else -> return@setOnItemSelectedListener false
            }
            if (pickMode && tab != Tab.SOURCES) {
                // 选择模式下禁止切换
                binding.bottomNavigation.menu.findItem(R.id.nav_sources).isChecked = true
                return@setOnItemSelectedListener false
            }
            showTab(tab)
            true
        }
    }

    private fun showTab(tab: Tab, force: Boolean = false) {
        if (!force && activeTab == tab) {
            updateTitle(tab)
            return
        }
        activeTab = tab
        val fm = supportFragmentManager
        val tags = listOf(TAG_SOURCES, TAG_PLAYER, TAG_SCHEDULE, TAG_OUTPUT)
        val targetTag = when (tab) {
            Tab.SOURCES -> TAG_SOURCES
            Tab.PLAYER -> TAG_PLAYER
            Tab.SCHEDULE -> TAG_SCHEDULE
            Tab.OUTPUT -> TAG_OUTPUT
        }
        fm.beginTransaction().apply {
            tags.forEach { tag ->
                val fragment = fm.findFragmentByTag(tag) ?: return@forEach
                if (tag == targetTag) show(fragment) else hide(fragment)
            }
        }.commit()
        binding.bottomNavigation.menu.findItem(
            when (tab) {
                Tab.SOURCES -> R.id.nav_sources
                Tab.PLAYER -> R.id.nav_player
                Tab.SCHEDULE -> R.id.nav_schedule
                Tab.OUTPUT -> R.id.nav_output
            }
        ).isChecked = true
        updateTitle(tab)
        invalidateOptionsMenu()
        (fm.findFragmentByTag(targetTag) as? Fragment)?.let { fragment ->
            fragment.view?.let { ViewCompat.requestApplyInsets(it) }
        }
        AppLog.d("MainActivity", "切换标签: $tab")
    }

    private fun updateTitle(tab: Tab) {
        supportActionBar?.title = if (pickMode) {
            getString(R.string.player_pick_title)
        } else when (tab) {
            Tab.SOURCES -> getString(R.string.sources_title)
            Tab.PLAYER -> getString(R.string.player_title)
            Tab.SCHEDULE -> getString(R.string.schedule_title)
            Tab.OUTPUT -> getString(R.string.output_title)
        }
    }

    // ============ 菜单 ============

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.clear()
        menuInflater.inflate(R.menu.menu_main, menu)
        when (activeTab) {
            Tab.SOURCES -> menuInflater.inflate(R.menu.menu_sources, menu)
            Tab.SCHEDULE -> menuInflater.inflate(R.menu.menu_schedule, menu)
            Tab.PLAYER, Tab.OUTPUT -> Unit
        }
        if (pickMode) {
            menu.clear()
            menu.add(0, MENU_CANCEL_PICK, 0, getString(R.string.player_pick_cancel))
                .setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS)
        }
        return true
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            MENU_CANCEL_PICK -> {
                cancelPick()
                true
            }
            R.id.action_logs -> {
                startActivity(Intent(this, LogsActivity::class.java))
                true
            }
            R.id.action_add_task -> {
                scheduleFragment().openEditor(null, null)
                true
            }
            R.id.action_background_settings -> {
                // 澎湃OS/MIUI 的“自启动、省电策略”位于应用详情页
                runCatching {
                    startActivity(
                        Intent(
                            android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            android.net.Uri.parse("package:$packageName")
                        )
                    )
                }
                true
            }
            else -> sourcesFragment().handleMenu(item.itemId) || super.onOptionsItemSelected(item)
        }
    }

    // ============ 选择模式 ============

    val isPicking: Boolean get() = pickMode

    fun onStationClicked(station: RadioStation) {
        if (pickMode) {
            completePick(station)
        } else {
            playStation(station)
        }
    }

    fun playStation(station: RadioStation) {
        showTab(Tab.PLAYER)
        lifecycleScope.launch {
            try {
                val outputs = resolvePlayOutputs()
                val started = PlaybackService.play(this@MainActivity, station.id, outputs)
                if (!started) {
                    showMessage("无法启动播放服务，请检查后台运行权限")
                }
                AppLog.i(
                    "MainActivity",
                    "播放电台 ${station.name}，输出=${outputs.joinToString { it.deviceId?.toString() ?: "本地" }}"
                )
            } catch (e: Exception) {
                AppLog.e("MainActivity", "播放电台失败 ${station.name}", e)
                showMessage("播放失败：${e.message ?: "未知错误"}")
            }
        }
    }

    private suspend fun resolvePlayOutputs(): List<com.radio.xiaomiapp.core.model.OutputTarget> {
        val state = com.radio.xiaomiapp.player.PlayerStateHolder.state.value
        if (state.status != com.radio.xiaomiapp.player.PlayerStateHolder.Status.IDLE &&
            state.outputs.isNotEmpty()
        ) {
            return state.outputs.map {
                com.radio.xiaomiapp.core.model.OutputTarget(
                    it.deviceId.takeIf { id -> id > 0 },
                    it.channels,
                    it.localRoute
                )
            }
        }
        val saved = com.radio.xiaomiapp.player.PlaybackOutputPrefs.lastOutputs(this)
        if (saved.isNotEmpty()) return saved
        return withContext(Dispatchers.IO) {
            val device = app.speakerRepository.getDefault()
            com.radio.xiaomiapp.core.model.OutputTarget.single(device?.id)
        }
    }

    fun beginPickForPlayer() {
        pickMode = true
        applyPickUi()
        showTab(Tab.SOURCES, force = true)
    }

    private fun applyPickUi() {
        binding.bottomNavigation.menu.findItem(R.id.nav_sources).isEnabled = false
        binding.bottomNavigation.menu.findItem(R.id.nav_player).isEnabled = false
        binding.bottomNavigation.menu.findItem(R.id.nav_schedule).isEnabled = false
        binding.bottomNavigation.menu.findItem(R.id.nav_output).isEnabled = false
        sourcesFragment().setPickMode(true)
        invalidateOptionsMenu()
        supportActionBar?.title = getString(R.string.player_pick_title)
    }

    private fun completePick(station: RadioStation) {
        clearPick()
        showTab(Tab.PLAYER)
        lifecycleScope.launch {
            try {
                val outputs = resolvePlayOutputs()
                PlaybackService.play(this@MainActivity, station.id, outputs)
            } catch (e: Exception) {
                AppLog.e("MainActivity", "选择电台后播放失败", e)
                showMessage("播放失败：${e.message ?: "未知错误"}")
            }
        }
    }

    /** 取消选择：回到播放器，保持原播放状态 */
    private fun cancelPick() {
        clearPick()
        showTab(Tab.PLAYER)
    }

    private fun clearPick() {
        pickMode = false
        listOf(R.id.nav_sources, R.id.nav_player, R.id.nav_schedule, R.id.nav_output).forEach {
            binding.bottomNavigation.menu.findItem(it).isEnabled = true
        }
        sourcesFragment().setPickMode(false)
        invalidateOptionsMenu()
        updateTitle(activeTab)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (pickMode) {
            cancelPick()
        } else {
            super.onBackPressed()
        }
    }

    // ============ 跨页面操作 ============

    fun openScheduleEditor(stationId: Long?, outputsSpec: String?) {
        showTab(Tab.SCHEDULE)
        scheduleFragment().openEditor(stationId, outputsSpec)
    }

    /** 所有输出选择/扫描/设备管理集中到“输出”标签页 */
    fun openOutputTab() {
        showTab(Tab.OUTPUT)
    }

    fun showMessage(message: String) {
        if (isFinishing || isDestroyed) return
        MaterialAlertDialogBuilder(this)
            .setMessage(message)
            .setPositiveButton(R.string.common_ok, null)
            .show()
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATION)
        }
    }

    private fun sourcesFragment(): SourcesFragment =
        supportFragmentManager.findFragmentByTag(TAG_SOURCES) as SourcesFragment

    private fun scheduleFragment(): ScheduleFragment =
        supportFragmentManager.findFragmentByTag(TAG_SCHEDULE) as ScheduleFragment
}
