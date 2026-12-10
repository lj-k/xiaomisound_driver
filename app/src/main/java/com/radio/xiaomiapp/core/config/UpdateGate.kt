package com.radio.xiaomiapp.core.config

import java.util.concurrent.atomic.AtomicBoolean

/**
 * 全局更新互斥：避免启动自动更新与手动“更新拉取”同时发起重复请求。
 * 版本：0.1.4
 */
object UpdateGate {

    private val running = AtomicBoolean(false)

    fun tryAcquire(): Boolean = running.compareAndSet(false, true)

    fun release() {
        running.set(false)
    }
}
