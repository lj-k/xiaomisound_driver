package com.radio.xiaomiapp.ui.sources

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.util.DisplayLabels
import com.radio.xiaomiapp.core.util.ImageLoader
import com.radio.xiaomiapp.data.entity.RadioStation

/**
 * 电台列表适配器
 * 版本：0.1.3
 */
class StationAdapter(
    var pickMode: Boolean,
    private val onClick: (RadioStation) -> Unit,
    private val onFavorite: (RadioStation) -> Unit,
    private val onMore: (RadioStation, View) -> Unit
) : ListAdapter<RadioStation, StationAdapter.ViewHolder>(Diff) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_station, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class ViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val icon: ImageView = itemView.findViewById(R.id.iv_icon)
        private val name: TextView = itemView.findViewById(R.id.tv_name)
        private val meta: TextView = itemView.findViewById(R.id.tv_meta)
        private val dot: View = itemView.findViewById(R.id.status_dot)
        private val favorite: ImageButton = itemView.findViewById(R.id.btn_favorite)
        private val more: ImageButton = itemView.findViewById(R.id.btn_more)

        fun bind(station: RadioStation) {
            name.text = station.name
            meta.text = buildMeta(station)
            ImageLoader.load(station.iconUrl, icon)

            val color = when (station.connectionStatus) {
                RadioStation.STATUS_CONNECTABLE -> R.color.status_connectable
                RadioStation.STATUS_UNCONNECTABLE -> R.color.status_unconnectable
                RadioStation.STATUS_DETECTING -> R.color.status_detecting
                else -> R.color.status_untested
            }
            dot.backgroundTintList = ColorStateList.valueOf(
                ContextCompat.getColor(itemView.context, color)
            )

            favorite.setImageResource(
                if (station.isFavorite) R.drawable.ic_star else R.drawable.ic_star_outline
            )
            favorite.imageTintList = ColorStateList.valueOf(
                ContextCompat.getColor(
                    itemView.context,
                    if (station.isFavorite) R.color.mi_orange else R.color.text_hint
                )
            )
            favorite.visibility = if (pickMode) View.GONE else View.VISIBLE
            more.visibility = if (pickMode) View.GONE else View.VISIBLE

            itemView.setOnClickListener { onClick(station) }
            itemView.setOnLongClickListener {
                if (pickMode) return@setOnLongClickListener false
                onMore(station, itemView)
                true
            }
            favorite.setOnClickListener { onFavorite(station) }
            more.setOnClickListener { onMore(station, it) }
        }

        private fun buildMeta(station: RadioStation): String {
            val parts = mutableListOf<String>()
            DisplayLabels.country(station.country)
                .takeIf { it.isNotBlank() }?.let { parts += it }
            DisplayLabels.stationLanguage(station.language)
                .takeIf { it.isNotBlank() }?.let { parts += it }
            DisplayLabels.stationGenre(station)
                .takeIf { it.isNotBlank() }?.let { parts += it }
            if (parts.isEmpty()) {
                station.codec?.let { parts += it }
                if (station.bitrate > 0) parts += "${station.bitrate}kbps"
            }
            if (parts.isEmpty()) parts += DisplayLabels.provider(station.source)
            return parts.joinToString(" · ")
        }
    }

    private object Diff : DiffUtil.ItemCallback<RadioStation>() {
        override fun areItemsTheSame(oldItem: RadioStation, newItem: RadioStation): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: RadioStation, newItem: RadioStation): Boolean =
            oldItem == newItem
    }
}
