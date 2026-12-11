package com.radio.xiaomiapp.ui.devices

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.SpeakerDevice

/**
 * 设备列表适配器
 * 版本：0.1.7
 */
class DeviceAdapter(
    private val onSetDefault: (SpeakerDevice) -> Unit,
    private val onDelete: (SpeakerDevice) -> Unit
) : ListAdapter<SpeakerDevice, DeviceAdapter.VH>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_device, parent, false)
        return VH(view)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val name: TextView = itemView.findViewById(R.id.tv_name)
        private val badge: TextView = itemView.findViewById(R.id.tv_badge)
        private val detail: TextView = itemView.findViewById(R.id.tv_detail)
        private val status: TextView = itemView.findViewById(R.id.tv_status)
        private val delete: ImageButton = itemView.findViewById(R.id.btn_delete)

        fun bind(device: SpeakerDevice) {
            name.text = device.name
            badge.visibility = if (device.isDefault) View.VISIBLE else View.GONE
            detail.text = buildString {
                append(device.ipAddress)
                device.model?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                if (device.discoveredBy == "scan") {
                    append(" · 扫描发现")
                    append(
                        when {
                            device.canCast -> "，点击保存"
                            device.capabilities?.contains("miplay", true) == true ->
                                "，小米妙播直连"
                            device.capabilities?.contains("airplay", true) == true -> "，仅AirPlay"
                            device.capabilities?.contains("miio", true) == true -> "，仅小米妙播"
                            else -> "，无DLNA控制地址"
                        }
                    )
                } else {
                    append(" · ").append(if (device.canCast) "DLNA" else "无DLNA")
                }
            }
            status.text = itemView.context.getString(
                if (device.isOnline) R.string.devices_online else R.string.devices_offline
            )
            status.setTextColor(
                itemView.context.getColor(
                    if (device.isOnline) R.color.status_online else R.color.status_offline
                )
            )
            itemView.setOnClickListener { onSetDefault(device) }
            delete.setOnClickListener { onDelete(device) }
        }
    }

    private object Diff : DiffUtil.ItemCallback<SpeakerDevice>() {
        override fun areItemsTheSame(oldItem: SpeakerDevice, newItem: SpeakerDevice): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: SpeakerDevice, newItem: SpeakerDevice): Boolean =
            oldItem == newItem
    }
}
