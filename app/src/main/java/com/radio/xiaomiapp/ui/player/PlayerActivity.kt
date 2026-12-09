package com.radio.xiaomiapp.ui.player

import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.radio.xiaomiapp.R

/**
 * 播放器独立Activity（可选，供通知栏点击跳转）
 * version: 0.0.1
 */
class PlayerActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main) // 复用主布局
        finish() // 直接关闭，回退到主Activity
    }
}
