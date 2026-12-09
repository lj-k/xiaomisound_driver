package com.radio.xiaomiapp.ui.sources

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.databinding.ItemRadioSourceBinding

/**
 * 电台源列表适配器 —— 使用 ListAdapter 自动 DiffUtil。
 */
class RadioSourceAdapter(
    private val onClick: (RadioSource) -> Unit,
    private val onLongClick: (RadioSource) -> Unit,
    private val onFavoriteClick: (RadioSource) -> Unit
) : ListAdapter<RadioSource, RadioSourceAdapter.VH>(DIFF) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemRadioSourceBinding.inflate(
            LayoutInflater.from(parent.context), parent, false
        )
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(getItem(position))
    }

    inner class VH(private val binding: ItemRadioSourceBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(source: RadioSource) {
            binding.textName.text = source.name
            binding.textMeta.text = buildString {
                source.category?.let { append(it) }
                source.country?.let {
                    if (isNotEmpty()) append(" · ")
                    append(it)
                }
                source.language?.let {
                    if (isNotEmpty()) append(" · ")
                    append(it)
                }
                if (isEmpty()) append(source.streamUrl)
            }
            binding.textStatus.text = source.connectionStatusLabel()
            binding.favoriteIcon.setImageResource(
                if (source.isFavorite) R.drawable.ic_favorite_filled else R.drawable.ic_favorite_outline
            )

            binding.root.setOnClickListener { onClick(source) }
            binding.root.setOnLongClickListener {
                onLongClick(source); true
            }
            binding.favoriteIcon.setOnClickListener { onFavoriteClick(source) }
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<RadioSource>() {
            override fun areItemsTheSame(a: RadioSource, b: RadioSource) = a.id == b.id
            override fun areContentsTheSame(a: RadioSource, b: RadioSource) = a == b
        }
    }
}

private fun RadioSource.connectionStatusLabel(): String = when (connectionStatus) {
    RadioSource.STATUS_CONNECTABLE -> "● 可连接"
    RadioSource.STATUS_UNCONNECTABLE -> "● 不可连接"
    else -> "○ 未检测"
}
