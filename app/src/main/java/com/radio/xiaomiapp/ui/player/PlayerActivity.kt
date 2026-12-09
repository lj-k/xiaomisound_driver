package com.radio.xiaomiapp.ui.player

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.radio.xiaomiapp.R

/** 独立播放器 Activity —— 全屏播放入口。 */
class PlayerActivity : AppCompatActivity(R.layout.activity_main) {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.fragment_container, PlayerFragment())
                .commit()
        }
    }
}
