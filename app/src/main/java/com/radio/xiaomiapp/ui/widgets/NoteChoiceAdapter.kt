package com.radio.xiaomiapp.ui.widgets

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.TextView
import com.radio.xiaomiapp.R

/**
 * 筛选下拉适配器：左侧主词，右侧半高小字备注（最多两行）。
 * 小字字号为 8sp（主词 16sp 的一半），两行小字总高与主词一行相同，下拉项行高不变。
 * 版本：0.01
 */
class NoteChoiceAdapter<T>(
    context: Context,
    items: List<T>,
    private val labelOf: (T) -> String,
    private val noteOf: (T) -> String?
) : ArrayAdapter<T>(context, R.layout.item_filter_choice, items) {

    override fun getView(position: Int, convertView: View?, parent: ViewGroup): View =
        bind(position, convertView, parent)

    override fun getDropDownView(position: Int, convertView: View?, parent: ViewGroup): View =
        bind(position, convertView, parent)

    private fun bind(position: Int, convertView: View?, parent: ViewGroup): View {
        val view = convertView ?: LayoutInflater.from(context)
            .inflate(R.layout.item_filter_choice, parent, false)
        val item = getItem(position)
        view.findViewById<TextView>(R.id.tv_choice_label).text = item?.let(labelOf).orEmpty()
        val noteView = view.findViewById<TextView>(R.id.tv_choice_note)
        val note = item?.let(noteOf)
        noteView.text = note.orEmpty()
        noteView.visibility = if (note.isNullOrBlank()) View.GONE else View.VISIBLE
        return view
    }
}
