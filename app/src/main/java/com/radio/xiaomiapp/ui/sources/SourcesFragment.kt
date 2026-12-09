package com.radio.xiaomiapp.ui.sources

import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.ui.SourcesViewModel
import kotlinx.coroutines.launch

/**
 * 音频源 Fragment
 * version: 0.0.1
 */
class SourcesFragment : Fragment() {

    private lateinit var viewModel: SourcesViewModel
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: RadioSourceAdapter
    private lateinit var fab: FloatingActionButton
    private lateinit var searchEditText: EditText
    private lateinit var emptyView: View
    private lateinit var categoryContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setHasOptionsMenu(true)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.fragment_sources, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        viewModel = ViewModelProvider(requireActivity())[SourcesViewModel::class.java]

        recyclerView = view.findViewById(R.id.recycler_sources)
        fab = view.findViewById(R.id.fab_add)
        searchEditText = view.findViewById(R.id.et_search)
        emptyView = view.findViewById(R.id.view_empty)
        categoryContainer = view.findViewById(R.id.container_categories)

        setupRecyclerView()
        setupSearch()
        setupFab()
        observeData()
    }

    private fun setupRecyclerView() {
        adapter = RadioSourceAdapter(
            onItemClick = { source ->
                // 播放（通知播放器）
                (activity as? MainActivity)?.playSource(source)
            },
            onItemLongClick = { source ->
                showSourceOptions(source)
            },
            onFavoriteClick = { source ->
                viewModel.toggleFavorite(source)
            }
        )
        recyclerView.layoutManager = LinearLayoutManager(context)
        recyclerView.adapter = adapter
    }

    private fun setupSearch() {
        searchEditText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val query = s?.toString()?.trim().orEmpty()
                if (query.isEmpty()) {
                    viewModel.allSources.observe(viewLifecycleOwner) { list ->
                        adapter.submitList(list)
                    }
                } else {
                    viewModel.searchSources(query).observe(viewLifecycleOwner) { list ->
                        adapter.submitList(list)
                    }
                }
            }
        })
    }

    private fun setupFab() {
        fab.setOnClickListener {
            showAddOptions()
        }
    }

    private fun observeData() {
        viewModel.allSources.observe(viewLifecycleOwner) { sources ->
            adapter.submitList(sources)
            emptyView.visibility = if (sources.isEmpty()) View.VISIBLE else View.GONE
            recyclerView.visibility = if (sources.isEmpty()) View.GONE else View.VISIBLE
        }

        viewModel.categories.observe(viewLifecycleOwner) { cats ->
            updateCategoryChips(cats)
        }

        viewModel.error.observe(viewLifecycleOwner) { error ->
            error?.let {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(getString(R.string.common_error))
                    .setMessage(it)
                    .setPositiveButton(getString(R.string.common_ok), null)
                    .show()
                viewModel.clearError()
            }
        }

        viewModel.checkResults.observe(viewLifecycleOwner) { result ->
            // 可以显示结果Toast
        }
    }

    private fun updateCategoryChips(categories: List<String>) {
        categoryContainer.removeAllViews()
        // 添加"全部"标签
        val allChip = TextView(context).apply {
            text = getString(R.string.sources_category_all)
            setBackgroundResource(R.drawable.bg_chip_selected)
            setTextColor(resources.getColor(R.color.white, null))
            setPadding(16, 8, 16, 8)
            textSize = 12f
            setOnClickListener { /* 显示全部 */ }
        }
        categoryContainer.addView(allChip)

        categories.take(10).forEach { cat ->
            val chip = TextView(context).apply {
                text = cat
                setBackgroundResource(R.drawable.bg_chip)
                setTextColor(resources.getColor(R.color.text_secondary, null))
                setPadding(16, 8, 16, 8)
                textSize = 12f
            }
            categoryContainer.addView(chip)
        }
    }

    private fun showAddOptions() {
        val options = arrayOf(
            getString(R.string.add_source_title),
            getString(R.string.fetch_popular),
            getString(R.string.fetch_chinese),
            getString(R.string.fetch_shoutcast),
            getString(R.string.sources_favorites)
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.add_source_title))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showManualAddDialog()
                    1 -> viewModel.fetchOnlineSources(com.radio.xiaomiapp.ui.FetchType.POPULAR)
                    2 -> viewModel.fetchOnlineSources(com.radio.xiaomiapp.ui.FetchType.CHINESE)
                    3 -> viewModel.fetchOnlineSources(com.radio.xiaomiapp.ui.FetchType.SHOUTCAST)
                }
            }
            .show()
    }

    private fun showManualAddDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_source, null)
        val etUrl = dialogView.findViewById<EditText>(R.id.et_url)
        val etName = dialogView.findViewById<EditText>(R.id.et_name)
        val etCategory = dialogView.findViewById<EditText>(R.id.et_category)
        val etDescription = dialogView.findViewById<EditText>(R.id.et_description)
        val etWebsite = dialogView.findViewById<EditText>(R.id.et_website)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.add_source_title))
            .setView(dialogView)
            .setPositiveButton(getString(R.string.add_source_ok)) { _, _ ->
                val url = etUrl.text.toString().trim()
                val name = etName.text.toString().trim().ifEmpty { "未知电台" }
                if (url.isNotEmpty()) {
                    viewModel.addSource(
                        com.radio.xiaomiapp.data.entity.RadioSource(
                            name = name,
                            streamUrl = url,
                            category = etCategory.text.toString().trim().ifEmpty { null },
                            description = etDescription.text.toString().trim().ifEmpty { null },
                            website = etWebsite.text.toString().trim().ifEmpty { null }
                        )
                    )
                }
            }
            .setNegativeButton(getString(R.string.add_source_cancel), null)
            .show()
    }

    private fun showSourceOptions(source: com.radio.xiaomiapp.data.entity.RadioSource) {
        val options = arrayOf(
            "播放",
            getString(R.string.sources_check_connection),
            getString(R.string.add_source_description_label),
            getString(R.string.common_delete)
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(source.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> (activity as? MainActivity)?.playSource(source)
                    1 -> lifecycleScope.launch {
                        viewModel.checkConnections(listOf(source))
                    }
                    2 -> { /* 编辑 */ }
                    3 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setMessage("删除 ${source.name}？")
                            .setPositiveButton(getString(R.string.common_delete)) { _, _ ->
                                viewModel.deleteSource(source)
                            }
                            .setNegativeButton(getString(R.string.common_cancel), null)
                            .show()
                    }
                }
            }
            .show()
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_sources, menu)
        super.onCreateOptionsMenu(menu, inflater)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean {
        return when (item.itemId) {
            R.id.action_check_all -> {
                viewModel.allSources.observe(viewLifecycleOwner) { sources ->
                    viewModel.checkConnections(sources)
                }
                true
            }
            R.id.action_fetch_popular -> {
                viewModel.fetchOnlineSources(com.radio.xiaomiapp.ui.FetchType.POPULAR)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
