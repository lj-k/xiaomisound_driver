package com.radio.xiaomiapp.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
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
class MainActivity : AppCompatActivity() {

    private lateinit var bottomNav: BottomNavigationView
    private var currentFragment: Fragment? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        bottomNav = findViewById(R.id.bottom_navigation)
        bottomNav.setOnItemSelectedListener { menuItem ->
            val fragment = when (menuItem.itemId) {
                R.id.nav_sources -> SourcesFragment()
                R.id.nav_player -> PlayerFragment()
                R.id.nav_schedule -> ScheduleFragment()
                else -> return@setOnItemSelectedListener false
            }
            loadFragment(fragment)
            true
        }

        if (savedInstanceState == null) {
            loadFragment(SourcesFragment())
            bottomNav.selectedItemId = R.id.nav_sources
        }

        requestRequiredPermissions()
    }

    private fun loadFragment(fragment: Fragment) {
        currentFragment = fragment
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment)
            .commit()

        val titleRes = when (fragment) {
            is SourcesFragment -> R.string.sources_title
            is PlayerFragment -> R.string.player_title
            is ScheduleFragment -> R.string.schedule_title
            else -> R.string.app_name
        }
        supportActionBar?.title = getString(titleRes)
    }

    fun playSource(source: RadioSource) {
        bottomNav.selectedItemId = R.id.nav_player
    }

    private fun requestRequiredPermissions() {
        val permissionsToRequest = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED) {
            permissionsToRequest.add(Manifest.permission.ACCESS_FINE_LOCATION)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.NEARBY_WIFI_DEVICES)
                != PackageManager.PERMISSION_GRANTED) {
                permissionsToRequest.add(Manifest.permission.NEARBY_WIFI_DEVICES)
            }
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
