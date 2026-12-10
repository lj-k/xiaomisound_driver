package com.radio.xiaomiapp.ui.logs

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.databinding.ItemLogBinding

/**
 * 日志列表适配器
 * 版本：0.1.0
 */
class LogAdapter : RecyclerView.Adapter<LogAdapter.VH>() {

    private val lines = mutableListOf<String>()

    fun submit(newLines: List<String>) {
        lines.clear()
        lines.addAll(newLines)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemLogBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) = holder.bind(lines[position])

    override fun getItemCount(): Int = lines.size

    class VH(private val binding: ItemLogBinding) : RecyclerView.ViewHolder(binding.root) {
        fun bind(line: String) {
            binding.tvLogLine.text = line
            binding.tvLogLine.setTextColor(
                when {
                    line.contains(" E/") || line.contains(" E:") -> 0xFFC62828.toInt()
                    line.contains(" W/") -> 0xFFEF6C00.toInt()
                    else -> binding.root.context.getColor(R.color.text_secondary)
                }
            )
        }
    }
}
