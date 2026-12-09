package com.radio.xiaomiapp.ui.sources

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource

/**
 * 音频源列表 Adapter
 * version: 0.0.1
 */
class RadioSourceAdapter(
    private val onItemClick: (RadioSource) -> Unit,
    private val onItemLongClick: (RadioSource) -> Unit,
    private val onFavoriteClick: (RadioSource) -> Unit
) : ListAdapter<RadioSource, RadioSourceAdapter.SourceViewHolder>(SourceDiffCallback) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SourceViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_radio_source, parent, false)
        return SourceViewHolder(view)
    }

    override fun onBindViewHolder(holder: SourceViewHolder, position: Int) {
        holder.bind(getItem(position))
    }

    inner class SourceViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvName: TextView = itemView.findViewById(R.id.tv_source_name)
        private val tvUrl: TextView = itemView.findViewById(R.id.tv_source_url)
        private val tvCategory: TextView = itemView.findViewById(R.id.tv_category)
        private val tvStatus: TextView = itemView.findViewById(R.id.tv_status)
        private val ivFavorite: ImageView = itemView.findViewById(R.id.iv_favorite)

        fun bind(source: RadioSource) {
            tvName.text = source.name
            tvUrl.text = source.streamUrl.take(40) + if (source.streamUrl.length > 40) "..." else ""
            
            tvCategory.visibility = if (source.category != null) View.VISIBLE else View.GONE
            tvCategory.text = source.category

            // 状态显示
            when (source.connectionStatus) {
                RadioSource.STATUS_CONNECTABLE -> {
                    tvStatus.text = "● 可连接"
                    tvStatus.setTextColor(itemView.context.getColor(R.color.status_connectable))
                }
                RadioSource.STATUS_UNCONNECTABLE -> {
                    tvStatus.text = "● 无法连接"
                    tvStatus.setTextColor(itemView.context.getColor(R.color.status_unconnectable))
                }
                else -> {
                    tvStatus.text = "● 未检测"
                    tvStatus.setTextColor(itemView.context.getColor(R.color.status_untested))
                }
            }

            // 收藏
            ivFavorite.setImageResource(
                if (source.isFavorite) R.drawable.ic_favorite_filled
                else R.drawable.ic_favorite_outline
            )

            itemView.setOnClickListener { onItemClick(source) }
            itemView.setOnLongClickListener {
                onItemLongClick(source)
                true
            }
            ivFavorite.setOnClickListener { onFavoriteClick(source) }
        }
    }

    companion object {
        private val SourceDiffCallback = object : DiffUtil.ItemCallback<RadioSource>() {
            override fun areItemsTheSame(oldItem: RadioSource, newItem: RadioSource): Boolean =
                oldItem.id == newItem.id

            override fun areContentsTheSame(oldItem: RadioSource, newItem: RadioSource): Boolean =
                oldItem == newItem
        }
    }
}
