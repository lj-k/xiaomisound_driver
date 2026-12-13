package com.radio.xiaomiapp.ui.output

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.ImageButton
import android.widget.Spinner
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.model.ChannelMode
import com.radio.xiaomiapp.core.model.LocalRoute
import com.radio.xiaomiapp.data.entity.SpeakerDevice

/**
 * 输出页列表：分组标题、本机路由、已保存/扫描发现的设备。
 * 版本：0.01
 */
sealed interface OutputItem {
    fun key(): Any

    data class Header(val title: String) : OutputItem {
        override fun key(): Any = "header:$title"
    }

    data class Local(
        val route: LocalRoute,
        val selected: Boolean,
        val channel: ChannelMode
    ) : OutputItem {
        override fun key(): Any = route
    }

    data class Device(
        val device: SpeakerDevice,
        val discovered: Boolean,
        val selected: Boolean,
        val channel: ChannelMode
    ) : OutputItem {
        override fun key(): Any =
            if (device.id > 0) device.id else "discovered:${device.ipAddress}"
    }
}

class OutputAdapter(
    private val onToggle: (OutputItem, Boolean) -> Unit,
    private val onChannel: (OutputItem, ChannelMode) -> Unit,
    private val onMore: (OutputItem) -> Unit
) : ListAdapter<OutputItem, RecyclerView.ViewHolder>(Diff) {

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ROW = 1
        private val LOCAL_MODES = ChannelMode.entries.toList()
        private val MIPLAY_MODES = listOf(ChannelMode.STEREO, ChannelMode.LEFT, ChannelMode.RIGHT)
    }

    override fun getItemViewType(position: Int): Int =
        if (getItem(position) is OutputItem.Header) TYPE_HEADER else TYPE_ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderVH(inflater.inflate(R.layout.item_output_header, parent, false))
        } else {
            RowVH(inflater.inflate(R.layout.item_output_device, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val item = getItem(position)) {
            is OutputItem.Header -> (holder as HeaderVH).bind(item)
            is OutputItem.Local -> (holder as RowVH).bindLocal(item)
            is OutputItem.Device -> (holder as RowVH).bindDevice(item)
        }
    }

    private inner class HeaderVH(view: View) : RecyclerView.ViewHolder(view) {
        private val title: TextView = view.findViewById(R.id.tv_section)
        fun bind(item: OutputItem.Header) {
            title.text = item.title
        }
    }

    private inner class RowVH(view: View) : RecyclerView.ViewHolder(view) {
        private val check: CheckBox = view.findViewById(R.id.cb_play)
        private val name: TextView = view.findViewById(R.id.tv_name)
        private val note: TextView = view.findViewById(R.id.tv_note)
        private val detail: TextView = view.findViewById(R.id.tv_detail)
        private val channel: Spinner = view.findViewById(R.id.sp_channel)
        private val more: ImageButton = view.findViewById(R.id.btn_more)

        fun bindLocal(item: OutputItem.Local) {
            name.text = item.route.label
            note.visibility = View.GONE
            detail.text = when (item.route) {
                LocalRoute.SPEAKER -> "外放声音"
                LocalRoute.EARPIECE -> "听筒，适合私密收听"
                LocalRoute.BLUETOOTH -> "系统已连接的蓝牙音频设备"
            }
            more.visibility = View.GONE
            bindRow(item, item.selected, item.channel, LOCAL_MODES, enabled = true, showChannel = true)
        }

        fun bindDevice(item: OutputItem.Device) {
            val device = item.device
            name.text = if (item.discovered) "${device.name} · 未保存" else device.name
            val noteText = device.note?.takeIf { it.isNotBlank() }
            note.visibility = if (noteText == null) View.GONE else View.VISIBLE
            note.text = noteText
            detail.text = buildString {
                append(device.ipAddress)
                device.model?.takeIf { it.isNotBlank() }?.let { append(" · ").append(it) }
                append(" · ").append(capabilityLabel(device))
                append(" · ").append(if (device.isOnline) "在线" else "离线")
                if (item.discovered) append(" · 扫描发现")
            }
            more.visibility = View.VISIBLE
            more.setOnClickListener { onMore(item) }
            val supports = device.canCast || device.supportsMiPlay
            val buttonsEnabled = supports && !item.discovered
            val modes = if (device.supportsMiPlay) MIPLAY_MODES else emptyList()
            bindRow(
                item,
                item.selected,
                item.channel,
                modes,
                enabled = buttonsEnabled,
                showChannel = supports,
                dlnaOnly = supports && !device.supportsMiPlay
            )
        }

        private fun bindRow(
            item: OutputItem,
            selected: Boolean,
            selectedChannel: ChannelMode,
            modes: List<ChannelMode>,
            enabled: Boolean,
            showChannel: Boolean,
            dlnaOnly: Boolean = false
        ) {
            check.setOnCheckedChangeListener(null)
            check.isChecked = selected
            check.isEnabled = enabled
            check.setOnCheckedChangeListener { _, isChecked -> onToggle(item, isChecked) }

            channel.visibility = if (showChannel) View.VISIBLE else View.GONE
            channel.isEnabled = enabled && !dlnaOnly
            channel.setOnItemSelectedListener(null)
            if (dlnaOnly || modes.isEmpty()) {
                channel.adapter = ArrayAdapter(
                    channel.context,
                    android.R.layout.simple_spinner_dropdown_item,
                    listOf("原始立体声（DLNA）")
                )
                channel.setSelection(0, false)
            } else {
                channel.adapter = ArrayAdapter(
                    channel.context,
                    android.R.layout.simple_spinner_dropdown_item,
                    modes.map { it.label }
                )
                channel.setSelection(modes.indexOf(selectedChannel).coerceAtLeast(0), false)
                channel.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(
                        parent: android.widget.AdapterView<*>?,
                        view: View?,
                        position: Int,
                        id: Long
                    ) {
                        val mode = modes.getOrNull(position) ?: return
                        if (mode != selectedChannel) onChannel(item, mode)
                    }

                    override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
                }
            }
        }

        private fun capabilityLabel(device: SpeakerDevice): String {
            val caps = device.capabilities.orEmpty()
            return when {
                device.supportsMiPlay -> "小米妙播直连"
                caps.contains("airplay", true) -> "仅 AirPlay"
                caps.contains("miio", true) || caps.contains("miot", true) -> "小米妙播/MiIO"
                device.canCast -> "DLNA"
                else -> "无可用投放"
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<OutputItem>() {
        override fun areItemsTheSame(oldItem: OutputItem, newItem: OutputItem): Boolean =
            oldItem.key() == newItem.key()

        override fun areContentsTheSame(oldItem: OutputItem, newItem: OutputItem): Boolean =
            oldItem == newItem
    }
}
