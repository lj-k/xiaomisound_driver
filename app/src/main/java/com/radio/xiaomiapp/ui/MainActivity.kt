package com.radio.xiaomiapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.databinding.ActivityMainBinding
import com.radio.xiaomiapp.player.PlaybackService
import com.radio.xiaomiapp.ui.player.PlayerFragment
import com.radio.xiaomiapp.ui.schedule.ScheduleFragment
import com.radio.xiaomiapp.ui.sources.SourcesFragment

/**
 * 主 Activity —— 顶部 Toolbar + BottomNavigationView + Fragment 容器。
 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ -> }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        setSupportActionBar(binding.toolbar)

        requestEssentialPermissions()

        if (savedInstanceState == null) {
            loadFragment(SourcesFragment(), SourcesFragment.TAG)
            binding.bottomNav.selectedItemId = R.id.nav_sources
        }

        binding.bottomNav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_sources -> {
                    loadFragment(SourcesFragment(), SourcesFragment.TAG)
                    true
                }
                R.id.nav_player -> {
                    loadFragment(PlayerFragment(), PlayerFragment.TAG)
                    true
                }
                R.id.nav_schedule -> {
                    loadFragment(ScheduleFragment(), ScheduleFragment.TAG)
                    true
                }
                else -> false
            }
        }
    }

    private fun loadFragment(fragment: Fragment, tag: String) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment, tag)
            .commitAllowingStateLoss()
    }

    private fun requestEssentialPermissions() {
        val perms = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) perms += Manifest.permission.ACCESS_FINE_LOCATION

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) perms += Manifest.permission.POST_NOTIFICATIONS
        }

        if (perms.isNotEmpty()) {
            requestPermissions(perms.toTypedArray(), 1001)
        }

        // Android 13+ 通知权限需要单独申请
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    // ========================== 对外便捷入口 ==========================

    /** UI 调用此方法立即启动播放（本地）。 */
    fun playSource(source: RadioSource) {
        PlaybackService.start(this, source.streamUrl, null)
    }
}
