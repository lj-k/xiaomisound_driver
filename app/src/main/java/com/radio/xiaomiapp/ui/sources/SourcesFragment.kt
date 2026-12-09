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
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioSource
import com.radio.xiaomiapp.databinding.DialogAddSourceBinding
import com.radio.xiaomiapp.databinding.FragmentSourcesBinding
import com.radio.xiaomiapp.ui.SourcesViewModel
import kotlinx.coroutines.launch

/**
 * 电台源列表 Fragment。
 * - 顶部搜索框
 * - 分类 chips 横向滚动
 * - 列表展示（可点播放 / 长按删除）
 * - FAB 手动添加
 */
class SourcesFragment : Fragment(R.layout.fragment_sources) {

    companion object { const val TAG = "SourcesFragment" }

    private var _binding: FragmentSourcesBinding? = null
    private val binding get() = _binding!!

    private val viewModel: SourcesViewModel by viewModels()
    private lateinit var adapter: RadioSourceAdapter

    private var selectedCategory: String? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View {
        _binding = FragmentSourcesBinding.inflate(inflater, container, false)
        setHasOptionsMenu(true)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setupRecyclerView()
        setupSearch()
        setupFab()
        setupCategoryChips()
        observe()
    }

    private fun setupRecyclerView() {
        adapter = RadioSourceAdapter(
            onClick = { source ->
                requireActivity().intent
                (requireActivity() as? com.radio.xiaomiapp.ui.MainActivity)?.playSource(source)
            },
            onLongClick = { source -> showSourceMenu(source) },
            onFavoriteClick = { source -> viewModel.toggleFavorite(source) }
        )
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = adapter
    }

    private fun setupSearch() {
        binding.searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                viewModel.setQuery(s?.toString().orEmpty())
            }
        })
    }

    private fun setupFab() {
        binding.fabAdd.setOnClickListener { showAddDialog() }
    }

    private fun setupCategoryChips() {
        // 分类 chips 由观察者更新
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.sources.collect { list ->
                    adapter.submitList(list)
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.categories.collect { list ->
                    renderCategoryChips(list)
                }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.fetching.collect { loading ->
                    binding.progressBar.visibility = if (loading) View.VISIBLE else View.GONE
                }
            }
        }
    }

    private fun renderCategoryChips(categories: List<String>) {
        val container = binding.chipContainer
        container.removeAllViews()
        val all = getString(R.string.chip_all)
        val allChip = com.google.android.material.chip.Chip(requireContext()).apply {
            text = all
            isCheckable = true
            isChecked = selectedCategory == null
            setBackgroundResource(if (isChecked) R.drawable.bg_chip_selected else R.drawable.bg_chip)
            setOnCheckedChangeListener { buttonView, isChecked ->
                selectedCategory = if (isChecked) null else all
                syncChips()
            }
        }
        container.addView(allChip)
        categories.forEach { cat ->
            val chip = com.google.android.material.chip.Chip(requireContext()).apply {
                text = cat
                isCheckable = true
                setBackgroundResource(if (selectedCategory == cat) R.drawable.bg_chip_selected else R.drawable.bg_chip)
                setOnCheckedChangeListener { _, isChecked ->
                    selectedCategory = if (isChecked) cat else null
                    syncChips()
                }
            }
            container.addView(chip)
        }
    }

    private fun syncChips() {
        val container = binding.chipContainer
        for (i in 0 until container.childCount) {
            val chip = container.getChildAt(i) as? com.google.android.material.chip.Chip ?: continue
            val label = chip.text.toString()
            val match = if (i == 0) selectedCategory == null else selectedCategory == label
            chip.isChecked = match
        }
    }

    // ========================== 菜单 ==========================

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        inflater.inflate(R.menu.menu_sources, menu)
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean = when (item.itemId) {
        R.id.action_fetch_popular -> {
            viewModel.fetchOnlineSources(SourcesViewModel.FetchType.POPULAR)
            Toast.makeText(requireContext(), getString(R.string.toast_fetching), Toast.LENGTH_SHORT).show()
            true
        }
        R.id.action_fetch_chinese -> {
            viewModel.fetchOnlineSources(SourcesViewModel.FetchType.CHINESE)
            Toast.makeText(requireContext(), getString(R.string.toast_fetching), Toast.LENGTH_SHORT).show()
            true
        }
        R.id.action_check_all -> {
            viewLifecycleOwner.lifecycleScope.launch {
                viewModel.sources.value.let { viewModel.checkConnections(it) }
            }
            true
        }
        else -> super.onOptionsItemSelected(item)
    }

    // ========================== 对话框 ==========================

    private fun showAddDialog() {
        val dlg = DialogAddSourceBinding.inflate(layoutInflater)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_add_source_title)
            .setView(dlg.root)
            .setPositiveButton(R.string.common_save) { _, _ ->
                val name = dlg.inputName.text.toString().trim()
                val url = dlg.inputUrl.text.toString().trim()
                if (name.isBlank() || url.isBlank()) {
                    Toast.makeText(requireContext(), R.string.toast_invalid_input, Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                viewModel.addSource(
                    RadioSource(
                        name = name,
                        streamUrl = url,
                        description = dlg.inputDesc.text?.toString(),
                        category = dlg.inputCategory.text?.toString(),
                        language = dlg.inputLang.text?.toString()
                    )
                )
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun showSourceMenu(source: RadioSource) {
        val options = arrayOf(
            getString(R.string.menu_play),
            getString(R.string.menu_edit),
            getString(R.string.menu_delete),
            getString(R.string.menu_check_connection)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(source.name)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> (requireActivity() as? com.radio.xiaomiapp.ui.MainActivity)?.playSource(source)
                    1 -> showEditDialog(source)
                    2 -> viewModel.deleteSource(source)
                    3 -> viewModel.checkConnections(listOf(source))
                }
            }
            .show()
    }

    private fun showEditDialog(source: RadioSource) {
        val dlg = DialogAddSourceBinding.inflate(layoutInflater)
        dlg.inputName.setText(source.name)
        dlg.inputUrl.setText(source.streamUrl)
        dlg.inputDesc.setText(source.description)
        dlg.inputCategory.setText(source.category)
        dlg.inputLang.setText(source.language)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.dialog_edit_source_title)
            .setView(dlg.root)
            .setPositiveButton(R.string.common_save) { _, _ ->
                viewModel.updateSource(
                    source.copy(
                        name = dlg.inputName.text.toString().trim(),
                        streamUrl = dlg.inputUrl.text.toString().trim(),
                        description = dlg.inputDesc.text?.toString(),
                        category = dlg.inputCategory.text?.toString(),
                        language = dlg.inputLang.text?.toString()
                    )
                )
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
