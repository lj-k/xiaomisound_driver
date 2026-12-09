package com.radio.xiaomiapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.MenuItem
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.ui.sources.SourcesFragment
import com.radio.xiaomiapp.ui.player.PlayerFragment
import com.radio.xiaomiapp.ui.schedule.ScheduleFragment

/**
 * 主Activity - 包含三个底部导航标签页
 * version: 0.0.1
 */
class MainActivity : AppCompatActivity(), BottomNavigationView.OnItemSelectedListener {

    private lateinit var bottomNav: BottomNavigationView
    private var currentFragment: Fragment? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bottomNav = findViewById(R.id.bottom_navigation)
        bottomNav.setOnItemSelectedListener(this)

        // 默认选中音频源
        if (savedInstanceState == null) {
            loadFragment(SourcesFragment())
            bottomNav.selectedItemId = R.id.nav_sources
        }

        // 请求必要权限
        requestRequiredPermissions()
    }

    override fun onItemSelected(item: MenuItem): Boolean {
        val fragment = when (item.itemId) {
            R.id.nav_sources -> SourcesFragment()
            R.id.nav_player -> PlayerFragment()
            R.id.nav_schedule -> ScheduleFragment()
            else -> return false
        }
        loadFragment(fragment)
        return true
    }

    private fun loadFragment(fragment: Fragment) {
        currentFragment = fragment
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()

        // 更新标题
        val titleRes = when (fragment) {
            is SourcesFragment -> R.string.sources_title
            is PlayerFragment -> R.string.player_title
            is ScheduleFragment -> R.string.schedule_title
            else -> R.string.app_name
        }
        supportActionBar?.title = getString(titleRes)
    }

    /**
     * 播放指定音频源（从SourcesFragment调用）
     */
    fun playSource(source: RadioSource) {
        // 切换到播放器标签
        bottomNav.selectedItemId = R.id.nav_player
        // PlayerFragment需要知道播放哪个源
        // 这里通过ViewModel共享状态
    }

    private fun requestRequiredPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        // 位置权限 (Android 13及以下扫描WiFi需要)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        // 附近设备权限 (Android 13+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
            // 通知权限
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }

        if (permissionsToRequest.isNotEmpty()) {
            ActivityCompat.requestPermissions(
                this,
                permissionsToRequest.toTypedArray(),
                REQUEST_PERMISSIONS_CODE
            )
        }
    }

    companion object {
        private const val REQUEST_PERMISSIONS_CODE = 1001
    }
}
