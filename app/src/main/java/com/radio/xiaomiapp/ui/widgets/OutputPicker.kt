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
import com.radio.xiaomiapp.core.model.OutputTarget
import com.radio.xiaomiapp.data.entity.SpeakerDevice

/**
 * 多输出设备选择：可勾选多个设备，并为妙播/本地设备选择声道。
 * DLNA 设备按原始立体声播放，声道下拉禁用。
 * 版本：0.01
 */
object OutputPicker {

    private data class Row(
        val device: SpeakerDevice?,
        val check: CheckBox,
        val channel: Spinner,
        val modes: List<ChannelMode>,
        val supported: Boolean
    )

    fun show(
        context: Context,
        devices: List<SpeakerDevice>,
        initial: List<OutputTarget>,
        onConfirm: (List<OutputTarget>) -> Unit
    ) {
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }
        val scroll = ScrollView(context).apply { addView(container) }
        val initialMap = initial.associateBy { it.deviceId }
        val rows = mutableListOf<Row>()

        fun addRow(device: SpeakerDevice?) {
            val id = device?.id
            val supported = device == null || device.supportsMiPlay || device.canCast
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, dp(6), 0, dp(6))
            }
            val check = CheckBox(context).apply {
                text = device?.name ?: "手机本地"
                isChecked = if (initial.isEmpty()) device == null else initialMap.containsKey(id)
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
                val selected = initialMap[id]?.channels?.takeIf { it in modes } ?: ChannelMode.STEREO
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
            rows += Row(device, check, channel, modes, supported)
        }

        addRow(null)
        devices.forEach { addRow(it) }
        if (devices.isEmpty()) {
            container.addView(TextView(context).apply {
                text = "未保存音箱；可先到“设备管理”扫描"
                textSize = 12f
                setPadding(0, dp(8), 0, 0)
            })
        }

        val dialog = MaterialAlertDialogBuilder(context)
            .setTitle("选择输出设备（可多选）")
            .setView(scroll)
            .setPositiveButton("确定", null)
            .setNegativeButton("取消", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = rows.filter { it.check.isChecked && it.supported }.map { row ->
                    val mode = if (row.device == null || row.device.supportsMiPlay) {
                        row.modes.getOrElse(row.channel.selectedItemPosition) { ChannelMode.STEREO }
                    } else {
                        ChannelMode.STEREO
                    }
                    OutputTarget(row.device?.id, mode)
                }.distinctBy { it.deviceId }
                if (selected.isEmpty()) {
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
