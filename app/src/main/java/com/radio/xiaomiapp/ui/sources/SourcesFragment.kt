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
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.ui.FetchType
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.ui.SourcesViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * 音频源 Fragment
 * version: 0.0.1
 */
class SourcesFragment : Fragment() {

    private lateinit var viewModel: SourcesViewModel
    private lateinit var recyclerView: RecyclerView
    private lateinit var adapter: RadioSourceAdapter
    private lateinit var fab: com.google.android.material.floatingactionbutton.FloatingActionButton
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
        setupFab()
        observeData()
    }

    private fun setupRecyclerView() {
        adapter = RadioSourceAdapter(
            onItemClick = { source ->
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

    private fun setupFab() {
        fab.setOnClickListener {
            showAddOptions()
        }
    }

    private fun observeData() {
        // 用 lifecycleScope 收集 Flow
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.allSources.collectLatest { sources ->
                adapter.submitList(sources)
                emptyView.visibility = if (sources.isEmpty()) View.VISIBLE else View.GONE
                recyclerView.visibility = if (sources.isEmpty()) View.GONE else View.VISIBLE
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.categories.collectLatest { cats ->
                updateCategoryChips(cats)
            }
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
    }

    private fun updateCategoryChips(categories: List<String>) {
        categoryContainer.removeAllViews()
        val allChip = TextView(context).apply {
            text = getString(R.string.sources_category_all)
            setBackgroundResource(R.drawable.bg_chip_selected)
            setTextColor(resources.getColor(R.color.white, null))
            setPadding(16, 8, 16, 8)
            textSize = 12f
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
            getString(R.string.fetch_shoutcast)
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.add_source_title))
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showManualAddDialog()
                    1 -> viewModel.fetchOnlineSources(FetchType.POPULAR)
                    2 -> viewModel.fetchOnlineSources(FetchType.CHINESE)
                    3 -> viewModel.fetchOnlineSources(FetchType.SHOUTCAST)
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
                        RadioSource(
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

    private fun showSourceOptions(source: RadioSource) {
        val options = arrayOf(
            "播放",
            getString(R.string.sources_check_connection),
            getString(R.string.common_delete)
        )

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(source.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> (activity as? MainActivity)?.playSource(source)
                    1 -> lifecycleScope.launch(Dispatchers.IO) {
                        viewModel.checkConnections(listOf(source))
                    }
                    2 -> {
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
                viewLifecycleOwner.lifecycleScope.launch {
                    viewModel.allSources.collectLatest { sources ->
                        viewModel.checkConnections(sources)
                    }
                }
                true
            }
            R.id.action_fetch_popular -> {
                viewModel.fetchOnlineSources(FetchType.POPULAR)
                true
            }
            else -> super.onOptionsItemSelected(item)
        }
    }
}
