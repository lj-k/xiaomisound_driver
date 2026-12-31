package com.radio.xiaomiapp.ui.widgets

import android.content.Context
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.data.entity.SpeakerDevice

/**
 * 多输出设备选择：可勾选多个设备，并为本机/妙播设备选择声道。
 * DLNA 设备按原始立体声播放，声道下拉禁用。
 * 0.4.11：新增 allowEmpty（备用输出场景），允许“不使用备用”清空选择。
 * 版本：0.4.11
 */
object OutputPicker {

    private data class Row(
        val device: SpeakerDevice?,
        val localRoute: LocalRoute?,
        val check: CheckBox,
        val channel: Spinner,
        val modes: List<ChannelMode>,
        val supported: Boolean
    ) {
        fun key(): Any = device?.id ?: localRoute ?: LocalRoute.SPEAKER
    }

    fun show(
        context: Context,
        devices: List<SpeakerDevice>,
        initial: List<OutputTarget>,
        /** true：备用输出场景，允许留空（“不使用备用”），标题与空选校验相应放宽 */
        allowEmpty: Boolean = false,
        onConfirm: (List<OutputTarget>) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val scroll = ScrollView(context).apply { addView(container) }
        val initialMap = initial.associateBy { it.key() }
        val rows = mutableListOf<Row>()

        fun addRow(device: SpeakerDevice?, localRoute: LocalRoute?) {
            val key = device?.id ?: localRoute ?: LocalRoute.SPEAKER
            val supported = device == null || device.supportsMiPlay || device.canCast
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val check = CheckBox(context).apply {
                text = device?.name ?: (localRoute ?: LocalRoute.SPEAKER).label
                isChecked = when {
                    initial.isNotEmpty() -> initialMap.containsKey(key)
                    // 备用输出默认“不使用”，因此不预勾选任何设备
                    allowEmpty -> false
                    // 主输出默认选中手机扬声器
                    else -> device == null && localRoute == LocalRoute.SPEAKER
                }
                isEnabled = supported
            }
            val modes = if (device == null) {
                ChannelMode.entries.toList()
            } else {
                listOf(ChannelMode.STEREO, ChannelMode.LEFT, ChannelMode.RIGHT)
            }
            val channel = Spinner(context).apply {
                layoutParams = LinearLayout.LayoutParams(dp(150), ViewGroup.LayoutParams.WRAP_CONTENT)
                adapter = if (device == null || device.supportsMiPlay) {
                    ArrayAdapter(
                        context,
                        android.R.layout.simple_spinner_dropdown_item,
                        modes.map { it.label }
                    )
                } else {
                    ArrayAdapter(
                        context,
                        android.R.layout.simple_spinner_dropdown_item,
                        listOf("原始立体声（DLNA）")
                    )
                }
                isEnabled = supported && (device == null || device.supportsMiPlay) && check.isChecked
                val selected = initialMap[key]?.channels?.takeIf { it in modes } ?: ChannelMode.STEREO
                setSelection(modes.indexOf(selected).coerceAtLeast(0), false)
            }
            check.setOnCheckedChangeListener { _, checked ->
                channel.isEnabled = checked && supported &&
                    (device == null || device.supportsMiPlay)
            }
            row.addView(
                check,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
            row.addView(channel)
            container.addView(row)
            rows += Row(device, localRoute, check, channel, modes, supported)
        }

        addRow(null, LocalRoute.SPEAKER)
        addRow(null, LocalRoute.EARPIECE)
        addRow(null, LocalRoute.BLUETOOTH)
        devices.forEach { addRow(it, null) }
        if (devices.isEmpty()) {
            container.addView(TextView(context).apply {
                text = "未保存音箱；可到“输出”页扫描"
                textSize = 12f
                setPadding(0, dp(8), 0, 0)
            })
        }

        val builder = MaterialAlertDialogBuilder(context)
            .setTitle(if (allowEmpty) "选择备用输出（可多选）" else "选择输出设备（可多选）")
            .setView(scroll)
            .setPositiveButton("确定", null)
            .setNegativeButton("取消", null)
        // 备用输出是唯一允许留空的场景：提供显式的“不使用备用”清空入口
        if (allowEmpty) builder.setNeutralButton("不使用备用", null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            if (allowEmpty) {
                dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                    dialog.dismiss()
                    onConfirm(emptyList())
                }
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = rows.filter { it.check.isChecked && it.supported }.map { row ->
                    val mode = if (row.device == null || row.device.supportsMiPlay) {
                        row.modes.getOrElse(row.channel.selectedItemPosition) { ChannelMode.STEREO }
                    } else {
                        ChannelMode.STEREO
                    }
                    OutputTarget(row.device?.id, mode, row.localRoute ?: LocalRoute.SPEAKER)
                }.distinctBy { it.key() }
                if (selected.isEmpty() && !allowEmpty) {
                    Toast.makeText(context, "请至少选择一个输出设备", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                dialog.dismiss()
                onConfirm(selected)
            }
        }
        dialog.show()
    }
}
