package com.radio.xiaomiapp.ui.sources

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.PopupMenu
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.util.DisplayLabels
import com.radio.xiaomiapp.core.util.StationFacets
import com.radio.xiaomiapp.core.util.StationFilter
import com.radio.xiaomiapp.core.util.TagNormalizer
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.databinding.FragmentSourcesBinding
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.ui.SourcesViewModel
import com.radio.xiaomiapp.ui.widgets.NoteChoiceAdapter
import kotlinx.coroutines.launch

/**
 * 音频源列表页
 * 0.1.8：风格下拉项带半高小字备注，备注来自近义词库。
 * 版本：0.1.8
 */
class SourcesFragment : Fragment() {

    private var _binding: FragmentSourcesBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: SourcesViewModel
    private lateinit var adapter: StationAdapter
    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRunnable: Runnable? = null
    private var pickMode = false
    private var filterSnapshot = StationFilter()
    private var pendingScrollStationId: Long? = null
    private var pendingExport: (() -> Unit)? = null
    private val writePermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) pendingExport?.invoke() else {
                Toast.makeText(requireContext(), "需要存储权限才能保存到下载目录", Toast.LENGTH_LONG).show()
            }
            pendingExport = null
        }

    private data class FilterChoice(
        val value: String?,
        val label: String,
        val count: Int,
        val note: String? = null
    ) {
        override fun toString(): String = label
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentSourcesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[SourcesViewModel::class.java]

        setupRecycler()
        setupSearch()
        setupFilters()
        setupFab()
        setupImeAndFab()
        observe()
    }

    /** 搜索键盘弹出时隐藏 FAB，避免“+”按钮上浮遮挡筛选标签 */
    private fun setupImeAndFab() {
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (!pickMode) {
                binding.fabAdd.visibility = if (ime > 0) View.GONE else View.VISIBLE
            }
            insets
        }
        binding.etSearch.setOnFocusChangeListener { _, hasFocus ->
            if (!pickMode) {
                binding.fabAdd.visibility = if (hasFocus) View.GONE else View.VISIBLE
            }
        }
        ViewCompat.requestApplyInsets(binding.root)
    }

    private fun setupRecycler() {
        adapter = StationAdapter(
            pickMode = pickMode,
            onClick = { station ->
                // 播放会更新 lastPlayedAt 导致重排，记录 id 以便滚动回该条目
                pendingScrollStationId = station.id
                (activity as? MainActivity)?.onStationClicked(station)
            },
            onFavorite = { station ->
                // 收藏后列表会按“收藏优先”重排，记录 id 以便滚动到新位置，
                // 避免用户看到条目从当前视口消失。
                pendingScrollStationId = station.id
                viewModel.toggleFavorite(station)
            },
            onMore = { station, anchor -> showMoreMenu(station, anchor) }
        )
        binding.recyclerSources.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerSources.adapter = adapter
    }

    private fun setupSearch() {
        binding.etSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                searchRunnable?.let { searchHandler.removeCallbacks(it) }
                val runnable = Runnable { viewModel.setQuery(s?.toString().orEmpty()) }
                searchRunnable = runnable
                searchHandler.postDelayed(runnable, 300)
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })
    }

    private fun setupFilters() {
        binding.chipFavorite.setOnClickListener {
            val filter = viewModel.filter.value
            viewModel.setFilter(filter.copy(favoritesOnly = !filter.favoritesOnly))
        }
        binding.btnClearFilter.setOnClickListener {
            viewModel.clearFilter()
            binding.etSearch.setText("")
        }
        listOf(
            binding.filterRegion,
            binding.filterLanguage,
            binding.filterGenre,
            binding.filterStatus,
            binding.filterProvider
        ).forEach { view ->
            view.dropDownWidth = (280 * resources.displayMetrics.density).toInt()
        }
    }

    private fun setupFab() {
        binding.fabAdd.setOnClickListener { showAddDialog() }
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    // 列表与五维分面来自同一次后台计算，计数不会落后于列表
                    viewModel.computation.collect { comp ->
                        // 与计算同帧刷新筛选快照，避免下拉选中态落后一帧
                        filterSnapshot = viewModel.filter.value
                        val target = pendingScrollStationId
                        adapter.submitList(comp.filtered) {
                            if (target != null) {
                                val index = comp.filtered.indexOfFirst { it.id == target }
                                if (index >= 0) binding.recyclerSources.scrollToPosition(index)
                                pendingScrollStationId = null
                            }
                        }
                        binding.tvResultCount.text = getString(R.string.filter_result_fmt, comp.filtered.size)
                        val empty = comp.filtered.isEmpty()
                        binding.viewEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                        binding.recyclerSources.visibility = if (empty) View.GONE else View.VISIBLE
                        binding.viewEmpty.setText(
                            if (filterSnapshot.isActive) R.string.sources_empty_filter else R.string.sources_empty
                        )
                        renderFilters(comp.stats)
                    }
                }
                launch {
                    viewModel.filter.collect { filter ->
                        filterSnapshot = filter
                        styleFavoriteChip(filter.favoritesOnly)
                        binding.btnClearFilter.visibility = if (filter.isActive) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.checkProgress.collect { progress ->
                        binding.tvProgress.text = if (progress == null) "" else {
                            getString(R.string.sources_checking_fmt, progress.first, progress.second)
                        }
                    }
                }
                launch {
                    viewModel.busy.collect { busy ->
                        if (busy) binding.tvProgress.setText(R.string.fetch_running)
                        else if (viewModel.checkProgress.value == null) binding.tvProgress.text = ""
                        binding.fabAdd.isEnabled = !busy
                    }
                }
                launch {
                    viewModel.progressText.collect { text ->
                        if (text.isNotBlank()) binding.tvProgress.text = text
                    }
                }
                launch {
                    viewModel.message.collect { message ->
                        if (!message.isNullOrBlank() && isAdded) {
                            Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show()
                            viewModel.consumeMessage()
                        }
                    }
                }
            }
        }
    }

    /**
     * 下拉选项随当前结果动态变化：计数、隐藏 0 选项（已选项保留在末尾）
     */
    private fun renderFilters(stats: StationFacets.Stats) {
        val facets = stats.facets

        bindFilter(
            binding.filterRegion,
            StationFacets.Dimension.COUNTRY,
            buildChoices(
                facets.countries,
                filterSnapshot.country,
                getString(R.string.filter_all_region),
                stats.allCounts[StationFacets.Dimension.COUNTRY] ?: 0,
                { it }
            )
        )
        bindFilter(
            binding.filterLanguage,
            StationFacets.Dimension.LANGUAGE,
            buildChoices(
                facets.languages,
                filterSnapshot.language,
                getString(R.string.filter_all_language),
                stats.allCounts[StationFacets.Dimension.LANGUAGE] ?: 0,
                { DisplayLabels.language(it) }
            )
        )
        bindFilter(
            binding.filterGenre,
            StationFacets.Dimension.GENRE,
            buildChoices(
                facets.genres,
                filterSnapshot.genre,
                getString(R.string.filter_all_genre),
                stats.allCounts[StationFacets.Dimension.GENRE] ?: 0,
                { DisplayLabels.genre(it) },
                { TagNormalizer.genreNote(it) }
            )
        )
        bindFilter(
            binding.filterStatus,
            StationFacets.Dimension.STATUS,
            buildChoices(
                facets.statuses,
                filterSnapshot.status,
                getString(R.string.filter_all_status),
                stats.allCounts[StationFacets.Dimension.STATUS] ?: 0,
                { statusLabel(it) }
            )
        )
        bindFilter(
            binding.filterProvider,
            StationFacets.Dimension.PROVIDER,
            buildChoices(
                facets.providers,
                filterSnapshot.provider,
                getString(R.string.filter_all_provider),
                stats.allCounts[StationFacets.Dimension.PROVIDER] ?: 0,
                { DisplayLabels.provider(it) }
            )
        )
    }

    private fun buildChoices(
        options: List<StationFacets.Option>,
        selected: String?,
        allLabel: String,
        allCount: Int,
        labelOf: (String) -> String,
        noteOf: (String) -> String? = { null }
    ): List<FilterChoice> {
        val list = mutableListOf<FilterChoice>()
        list += FilterChoice(null, "$allLabel ($allCount)", allCount)
        options.asSequence()
            .filter { option -> option.count > 0 || option.value.equals(selected, ignoreCase = true) }
            .forEach { option ->
                list += FilterChoice(
                    option.value,
                    "${labelOf(option.value)} (${option.count})",
                    option.count,
                    noteOf(option.value)
                )
            }
        return list
    }

    private fun bindFilter(
        view: AutoCompleteTextView,
        dimension: StationFacets.Dimension,
        choices: List<FilterChoice>
    ) {
        view.setAdapter(
            NoteChoiceAdapter(requireContext(), choices, { it.label }, { it.note })
        )
        view.dropDownWidth = (280 * resources.displayMetrics.density).toInt()
        view.setOnClickListener { view.showDropDown() }
        view.setOnItemClickListener { _, _, position, _ ->
            applyFilterDimension(dimension, choices.getOrNull(position)?.value)
        }
        val selected = filterValue(filterSnapshot, dimension)
        val selectedChoice = choices.firstOrNull { it.value.equals(selected, ignoreCase = true) }
        if (selected != null) {
            view.setText(selectedChoice?.label ?: selected, false)
        } else {
            view.setText("", false)
        }
    }

    private fun applyFilterDimension(dimension: StationFacets.Dimension, value: String?) {
        val filter = viewModel.filter.value
        viewModel.setFilter(
            when (dimension) {
                StationFacets.Dimension.COUNTRY -> filter.copy(country = value)
                StationFacets.Dimension.LANGUAGE -> filter.copy(language = value)
                StationFacets.Dimension.GENRE -> filter.copy(genre = value)
                StationFacets.Dimension.STATUS -> filter.copy(status = value)
                StationFacets.Dimension.PROVIDER -> filter.copy(provider = value)
            }
        )
    }

    private fun filterValue(filter: StationFilter, dimension: StationFacets.Dimension): String? =
        when (dimension) {
            StationFacets.Dimension.COUNTRY -> filter.country
            StationFacets.Dimension.LANGUAGE -> filter.language
            StationFacets.Dimension.GENRE -> filter.genre
            StationFacets.Dimension.STATUS -> filter.status
            StationFacets.Dimension.PROVIDER -> filter.provider
        }

    private fun statusLabel(status: String): String = when (status) {
        RadioStation.STATUS_CONNECTABLE -> getString(R.string.status_connectable)
        RadioStation.STATUS_UNCONNECTABLE -> getString(R.string.status_unconnectable)
        RadioStation.STATUS_DETECTING -> getString(R.string.status_detecting)
        else -> getString(R.string.status_untested)
    }

    private fun styleFavoriteChip(active: Boolean) {
        binding.chipFavorite.setBackgroundResource(
            if (active) R.drawable.bg_chip_selected else R.drawable.bg_chip
        )
        binding.chipFavorite.setTextColor(
            ContextCompat.getColor(
                requireContext(),
                if (active) R.color.white else R.color.text_secondary
            )
        )
    }

    fun setPickMode(enabled: Boolean) {
        pickMode = enabled
        if (::adapter.isInitialized) {
            adapter.pickMode = enabled
            adapter.notifyDataSetChanged()
        }
        if (_binding != null) {
            binding.fabAdd.visibility = if (enabled) View.GONE else View.VISIBLE
        }
    }

    // ============ 菜单与操作 ============

    fun handleMenu(itemId: Int): Boolean {
        return when (itemId) {
            R.id.action_fetch_online -> {
                showUpdateSourcesDialog()
                true
            }
            R.id.action_check_all -> {
                // 只检测当前筛选结果，避免用户筛选后仍检测全部
                viewModel.checkAll(viewModel.computation.value.filtered)
                true
            }
            R.id.action_site_update -> {
                showSiteUpdateDialog()
                true
            }
            R.id.action_add_schedule -> {
                addCurrentAsSchedule()
                true
            }
            R.id.action_export_database -> {
                exportDatabase()
                true
            }
            else -> false
        }
    }

    private fun exportDatabase() = withWritePermission {
        Toast.makeText(requireContext(), "正在生成数据库…", Toast.LENGTH_SHORT).show()
        viewModel.exportDatabase { path ->
            if (!isAdded) return@exportDatabase
            val message = if (path != null) {
                "已保存到：\n$path\n\n包含音频源、标签、连通性测试结果。"
            } else {
                "导出失败，请检查存储空间或下载目录权限。"
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(R.string.action_export_database)
                .setMessage(message)
                .setPositiveButton(R.string.common_ok, null)
                .show()
        }
    }

    private fun withWritePermission(action: () -> Unit) {
        val granted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                requireContext(),
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        if (granted) action() else {
            pendingExport = action
            writePermissionLauncher.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    private fun showAddDialog() {
        val dialogView = layoutInflater.inflate(R.layout.dialog_add_station, null)
        val etUrl = dialogView.findViewById<EditText>(R.id.et_url)
        val etName = dialogView.findViewById<EditText>(R.id.et_name)
        val etGenre = dialogView.findViewById<EditText>(R.id.et_genre)
        val etRegion = dialogView.findViewById<EditText>(R.id.et_region)
        val etLanguage = dialogView.findViewById<EditText>(R.id.et_language)

        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.add_station_title)
            .setView(dialogView)
            .setPositiveButton(R.string.common_save, null)
            .setNegativeButton(R.string.common_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                viewModel.addManual(
                    url = etUrl.text?.toString().orEmpty(),
                    name = etName.text?.toString().orEmpty(),
                    genre = etGenre.text?.toString().orEmpty(),
                    country = etRegion.text?.toString().orEmpty(),
                    language = etLanguage.text?.toString().orEmpty()
                ) { success, message ->
                    Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
                    if (success) dialog.dismiss()
                }
            }
        }
        dialog.show()
    }

    private fun showUpdateSourcesDialog() {
        val options = arrayOf(
            "全部源（推荐）",
            "仅中文 / 华语",
            "仅全球 / 多语言",
            "按风格：新闻",
            "按风格：音乐"
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.action_fetch_online)
            .setItems(options) { _, which ->
                when (which) {
                    0 -> updateSources(emptyList(), "全部源")
                    1 -> updateSources(
                        listOf("radio_browser", "wangroyal", "fm365", "aifm", "radiobunny"),
                        "中文 / 华语"
                    )
                    2 -> updateSources(
                        listOf("radio_browser_global", "pudone", "icecast", "somafm"),
                        "全球 / 多语言"
                    )
                    3 -> viewModel.fetchOnline(SourcesViewModel.FetchKind.NEWS)
                    else -> viewModel.fetchOnline(SourcesViewModel.FetchKind.MUSIC)
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun updateSources(ids: List<String>, label: String) {
        Toast.makeText(requireContext(), "正在更新：$label…", Toast.LENGTH_SHORT).show()
        viewModel.updateSites(ids) { summary ->
            if (isAdded) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(R.string.action_fetch_online)
                    .setMessage(summary)
                    .setPositiveButton(R.string.common_ok, null)
                    .show()
            }
        }
    }

    private fun showSiteUpdateDialog() {
        val providers = viewModel.stationsForProviderSelection()
        val names = providers.map { it.displayName }.toTypedArray()
        val checked = BooleanArray(providers.size) { true }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.site_update_title)
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(R.string.action_site_update) { _, _ ->
                val ids = providers.filterIndexed { index, _ -> checked[index] }.map { it.id }
                if (ids.isEmpty()) {
                    Toast.makeText(requireContext(), "请选择至少一个站点", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                updateSources(ids, "所选站点")
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun addCurrentAsSchedule() {
        val state = PlayerStateHolder.state.value
        val station = viewModel.allStations.value.firstOrNull { it.id == state.stationId }
        if (station == null) {
            Toast.makeText(requireContext(), "请先在播放页选择音频源", Toast.LENGTH_SHORT).show()
            return
        }
        val deviceId = state.deviceId.takeIf { it > 0 }
        (activity as? MainActivity)?.openScheduleEditor(station.id, deviceId)
    }

    private fun showMoreMenu(station: RadioStation, anchor: View) {
        val popup = PopupMenu(requireContext(), anchor)
        popup.menu.add(0, 1, 0, R.string.action_play)
        popup.menu.add(0, 2, 1, R.string.action_add_schedule)
        popup.menu.add(0, 3, 2, R.string.action_check)
        popup.menu.add(0, 4, 3, R.string.common_delete)
        popup.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                1 -> {
                    pendingScrollStationId = station.id
                    (activity as? MainActivity)?.playStation(station)
                }
                2 -> (activity as? MainActivity)?.openScheduleEditor(station.id, null)
                3 -> viewModel.checkOne(station)
                4 -> confirmDelete(station)
            }
            true
        }
        popup.show()
    }

    private fun confirmDelete(station: RadioStation) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage("删除音频源“${station.name}”？")
            .setPositiveButton(R.string.common_delete) { _, _ -> viewModel.delete(station) }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    override fun onDestroyView() {
        searchRunnable?.let { searchHandler.removeCallbacks(it) }
        super.onDestroyView()
        _binding = null
    }
}
