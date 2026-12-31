package com.radio.xiaomiapp.ui.schedule

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.util.TimeUtils
import com.radio.xiaomiapp.data.entity.ScheduleTask

/**
 * 定时任务卡片
 * 0.4.0：展示音量渐进秒数。
 * 0.4.11：输出设备行追加“｜备用 X”（未配置备用时不显示）。
 * 版本：0.4.11
 */
data class ScheduleItem(
    val task: ScheduleTask,
    val stationName: String?,
    val deviceName: String,
    val nextTriggerAt: Long?,
    val lastResult: String,
    /** 备用输出名称，空表示未配置 */
    val backupDeviceName: String = ""
)

class ScheduleCardAdapter(
    private val onToggle: (ScheduleItem, Boolean) -> Unit,
    private val onEdit: (ScheduleItem) -> Unit,
    private val onDelete: (ScheduleItem) -> Unit
) : ListAdapter<ScheduleItem, ScheduleCardAdapter.VH>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_schedule_task, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_name)
        private val switch: SwitchMaterial = itemView.findViewById(R.id.switch_enabled)
        private val station: TextView = itemView.findViewById(R.id.tv_station)
        private val device: TextView = itemView.findViewById(R.id.tv_device)
        private val time: TextView = itemView.findViewById(R.id.tv_time)
        private val repeat: TextView = itemView.findViewById(R.id.tv_repeat)
        private val next: TextView = itemView.findViewById(R.id.tv_next)
        private val last: TextView = itemView.findViewById(R.id.tv_last)
        private val edit: ImageButton = itemView.findViewById(R.id.btn_edit)
        private val delete: ImageButton = itemView.findViewById(R.id.btn_delete)

        fun bind(item: ScheduleItem) {
            val task = item.task
            name.text = task.name
            station.text = item.stationName
                ?: itemView.context.getString(R.string.schedule_no_station)
            station.setTextColor(
                itemView.context.getColor(
                    if (item.stationName == null) R.color.error else R.color.mi_orange
                )
            )
            device.text = buildString {
                append(itemView.context.getString(R.string.schedule_device))
                append("：").append(item.deviceName)
                if (item.backupDeviceName.isNotBlank()) {
                    append("｜").append(itemView.context.getString(R.string.schedule_backup_device))
                    append(" ").append(item.backupDeviceName)
                }
            }
            time.text = "${task.startTime} - ${task.stopTime}"
            repeat.text = buildString {
                append(itemView.context.getString(R.string.schedule_repeat))
                append("：")
                append(TimeUtils.describeRepeat(task.repeatMode, task.customDays))
                append(" · 音量 ").append(task.volume).append("%")
                append(" · 预缓冲 ").append(task.preloadMinutes).append(" 分钟")
                if (task.fadeInSeconds > 0) append(" · 渐进 ").append(task.fadeInSeconds).append(" 秒")
                if (!task.isEnabled) append(" · 已停用")
            }
            next.text = if (item.nextTriggerAt != null) {
                "${itemView.context.getString(R.string.schedule_next)}：" +
                    TimeUtils.formatDateTime(item.nextTriggerAt)
            } else {
                "${itemView.context.getString(R.string.schedule_next)}：-"
            }
            last.text = "${itemView.context.getString(R.string.schedule_last)}：${item.lastResult}"

            switch.contentDescription = task.name + " 启用开关"
            switch.setOnCheckedChangeListener(null)
            switch.isChecked = task.isEnabled
            switch.setOnCheckedChangeListener { _, isChecked -> onToggle(item, isChecked) }

            itemView.setOnClickListener { onEdit(item) }
            edit.setOnClickListener { onEdit(item) }
            delete.setOnClickListener { onDelete(item) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<ScheduleItem>() {
        override fun areItemsTheSame(oldItem: ScheduleItem, newItem: ScheduleItem): Boolean =
            oldItem.task.id == newItem.task.id

        override fun areContentsTheSame(oldItem: ScheduleItem, newItem: ScheduleItem): Boolean =
            oldItem == newItem
    }
}
