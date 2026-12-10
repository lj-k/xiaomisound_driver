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
import com.radio.xiaomiapp.ui.devices.DevicesActivity
import com.radio.xiaomiapp.ui.logs.LogsActivity
import com.radio.xiaomiapp.ui.player.PlayerFragment
import com.radio.xiaomiapp.ui.schedule.ScheduleFragment
import com.radio.xiaomiapp.ui.sources.SourcesFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 主界面：单 Activity + 三个标签页
 * 版本：0.1.0
 */
class MainActivity : AppCompatActivity() {

    companion object {
        private const val TAG_SOURCES = "tab_sources"
        private const val TAG_PLAYER = "tab_player"
        private const val TAG_SCHEDULE = "tab_schedule"
        private const val MENU_CANCEL_PICK = 99001
        private const val REQ_NOTIFICATION = 1001

        const val EXTRA_OPEN_TAB = "open_tab"
        const val TAB_SOURCES = "sources"
        const val TAB_PLAYER = "player"
        const val TAB_SCHEDULE = "schedule"
    }

    enum class Tab { SOURCES, PLAYER, SCHEDULE }

    private lateinit var binding: ActivityMainBinding
    private var activeTab = Tab.SOURCES
    private var pickMode = false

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
        showTab(tabFromIntent(intent), force = true)
        requestNotificationPermission()
    }

    private fun tabFromIntent(intent: Intent?): Tab = when (intent?.getStringExtra(EXTRA_OPEN_TAB)) {
        TAB_PLAYER -> Tab.PLAYER
        TAB_SCHEDULE -> Tab.SCHEDULE
        else -> Tab.SOURCES
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = tabFromIntent(intent)
        if (tab != activeTab) showTab(tab)
    }

    private fun applyInsets() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val controller = WindowInsetsControllerCompat(window, binding.root)
        controller.isAppearanceLightStatusBars = !isDark
        controller.isAppearanceLightNavigationBars = !isDark

        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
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
            fm.beginTransaction()
                .add(R.id.fragment_container, sources, TAG_SOURCES)
                .add(R.id.fragment_container, player, TAG_PLAYER)
                .add(R.id.fragment_container, schedule, TAG_SCHEDULE)
                .hide(player)
                .hide(schedule)
                .commitNow()
        }
    }

    private fun setupBottomNavigation() {
        binding.bottomNavigation.setOnItemSelectedListener { item ->
            val tab = when (item.itemId) {
                R.id.nav_sources -> Tab.SOURCES
                R.id.nav_player -> Tab.PLAYER
                R.id.nav_schedule -> Tab.SCHEDULE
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
        val tags = listOf(TAG_SOURCES, TAG_PLAYER, TAG_SCHEDULE)
        val targetTag = when (tab) {
            Tab.SOURCES -> TAG_SOURCES
            Tab.PLAYER -> TAG_PLAYER
            Tab.SCHEDULE -> TAG_SCHEDULE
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
        }
    }

    // ============ 菜单 ============

    override fun onCreateOptionsMenu(menu: Menu): Boolean {
        menu.clear()
        menuInflater.inflate(R.menu.menu_main, menu)
        when (activeTab) {
            Tab.SOURCES -> menuInflater.inflate(R.menu.menu_sources, menu)
            Tab.SCHEDULE -> menuInflater.inflate(R.menu.menu_schedule, menu)
            Tab.PLAYER -> Unit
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
            R.id.action_devices -> {
                startActivity(Intent(this, DevicesActivity::class.java))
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
            val device = resolvePlayDevice()
            PlaybackService.play(this@MainActivity, station.id, device?.id)
            AppLog.i("MainActivity", "播放电台 ${station.name}，设备=${device?.name ?: "本地"}")
        }
    }

    private suspend fun resolvePlayDevice(): com.radio.xiaomiapp.data.entity.SpeakerDevice? {
        val currentId = com.radio.xiaomiapp.player.PlayerStateHolder.state.value.deviceId
        return withContext(Dispatchers.IO) {
            if (currentId > 0) {
                app.speakerRepository.getById(currentId) ?: app.speakerRepository.getDefault()
            } else {
                app.speakerRepository.getDefault()
            }
        }
    }

    fun beginPickForPlayer() {
        pickMode = true
        binding.bottomNavigation.menu.findItem(R.id.nav_sources).isEnabled = false
        binding.bottomNavigation.menu.findItem(R.id.nav_player).isEnabled = false
        binding.bottomNavigation.menu.findItem(R.id.nav_schedule).isEnabled = false
        showTab(Tab.SOURCES, force = true)
        sourcesFragment().setPickMode(true)
        invalidateOptionsMenu()
        supportActionBar?.title = getString(R.string.player_pick_title)
    }

    private fun completePick(station: RadioStation) {
        clearPick()
        showTab(Tab.PLAYER)
        lifecycleScope.launch {
            val device = resolvePlayDevice()
            PlaybackService.play(this@MainActivity, station.id, device?.id)
        }
    }

    /** 取消选择：回到播放器，保持原播放状态 */
    private fun cancelPick() {
        clearPick()
        showTab(Tab.PLAYER)
    }

    private fun clearPick() {
        pickMode = false
        listOf(R.id.nav_sources, R.id.nav_player, R.id.nav_schedule).forEach {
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

    fun openScheduleEditor(stationId: Long?, deviceId: Long?) {
        showTab(Tab.SCHEDULE)
        scheduleFragment().openEditor(stationId, deviceId)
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
