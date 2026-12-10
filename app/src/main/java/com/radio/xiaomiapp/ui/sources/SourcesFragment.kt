package com.radio.xiaomiapp.ui.sources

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
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.SearchView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.databinding.FragmentSourcesBinding
import com.radio.xiaomiapp.player.PlayerStateHolder
import com.radio.xiaomiapp.ui.MainActivity
import com.radio.xiaomiapp.ui.SourcesViewModel
import kotlinx.coroutines.launch

/**
 * 电台源列表页
 * 版本：0.1.0
 */
class SourcesFragment : Fragment() {

    private var _binding: FragmentSourcesBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: SourcesViewModel
    private lateinit var adapter: StationAdapter
    private val searchHandler = Handler(Looper.getMainLooper())
    private var searchRunnable: Runnable? = null
    private var pickMode = false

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
        observe()
    }

    private fun setupRecycler() {
        adapter = StationAdapter(
            pickMode = pickMode,
            onClick = { station ->
                val activity = activity as? MainActivity
                activity?.onStationClicked(station)
            },
            onFavorite = { station -> viewModel.toggleFavorite(station) },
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
    }

    private fun setupFab() {
        binding.fabAdd.setOnClickListener { showAddDialog() }
    }

    private fun observe() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.filtered.collect { list ->
                        adapter.submitList(list)
                        binding.tvResultCount.text = getString(R.string.filter_result_fmt, list.size)
                        val empty = list.isEmpty()
                        binding.viewEmpty.visibility = if (empty) View.VISIBLE else View.GONE
                        binding.recyclerSources.visibility = if (empty) View.GONE else View.VISIBLE
                        val filter = viewModel.filter.value
                        binding.viewEmpty.setText(
                            if (filter.isActive) R.string.sources_empty_filter else R.string.sources_empty
                        )
                    }
                }
                launch {
                    viewModel.filter.collect { filter ->
                        styleFavoriteChip(filter.favoritesOnly)
                        binding.btnClearFilter.visibility = if (filter.isActive) View.VISIBLE else View.GONE
                    }
                }
                launch {
                    viewModel.countries.collect { updateDropdown(binding.filterRegion, it, "全部地区") }
                }
                launch {
                    viewModel.languages.collect { updateDropdown(binding.filterLanguage, it, "全部语言") }
                }
                launch {
                    viewModel.genres.collect { updateDropdown(binding.filterGenre, it, "全部风格") }
                }
                launch {
                    viewModel.providers.collect { updateDropdown(binding.filterProvider, it, "全部来源") }
                }
                launch {
                    val statuses = listOf(
                        getString(R.string.status_untested),
                        getString(R.string.status_connectable),
                        getString(R.string.status_unconnectable)
                    )
                    updateDropdown(binding.filterStatus, statuses, "全部状态")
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

    private fun updateDropdown(view: AutoCompleteTextView, values: List<String>, allLabel: String) {
        val items = listOf(allLabel) + values
        view.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_dropdown_item_1line, items))
        view.setOnClickListener { view.showDropDown() }
        view.setOnItemClickListener { _, _, position, _ ->
            val selected = if (position == 0) null else items[position]
            view.setText(selected ?: "", false)
            when (view.id) {
                R.id.filter_region -> viewModel.setFilter(viewModel.filter.value.copy(country = selected))
                R.id.filter_language -> viewModel.setFilter(viewModel.filter.value.copy(language = selected))
                R.id.filter_genre -> viewModel.setFilter(viewModel.filter.value.copy(genre = selected))
                R.id.filter_status -> viewModel.setFilter(
                    viewModel.filter.value.copy(status = selected?.toStatus())
                )
                R.id.filter_provider -> viewModel.setFilter(viewModel.filter.value.copy(provider = selected))
            }
        }
    }

    private fun String?.toStatus(): String? = when (this) {
        getString(R.string.status_connectable) -> RadioStation.STATUS_CONNECTABLE
        getString(R.string.status_unconnectable) -> RadioStation.STATUS_UNCONNECTABLE
        getString(R.string.status_untested) -> RadioStation.STATUS_UNTESTED
        else -> null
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
                showFetchDialog()
                true
            }
            R.id.action_check_all -> {
                viewModel.checkAll(viewModel.allStations.value)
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
            else -> false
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

    private fun showFetchDialog() {
        val options = arrayOf(
            getString(R.string.fetch_chinese_hot),
            getString(R.string.fetch_global_hot),
            getString(R.string.fetch_by_genre)
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.fetch_title)
            .setItems(options) { _, which ->
                val kind = when (which) {
                    0 -> SourcesViewModel.FetchKind.CHINESE_HOT
                    1 -> SourcesViewModel.FetchKind.GLOBAL_HOT
                    else -> SourcesViewModel.FetchKind.NEWS
                }
                viewModel.fetchOnline(kind)
            }
            .show()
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
                Toast.makeText(requireContext(), R.string.fetch_running, Toast.LENGTH_SHORT).show()
                viewModel.updateSites(ids) { summary ->
                    if (isAdded) {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle(R.string.site_update_title)
                            .setMessage(summary)
                            .setPositiveButton(R.string.common_ok, null)
                            .show()
                    }
                }
            }
            .setNegativeButton(R.string.common_cancel, null)
            .show()
    }

    private fun addCurrentAsSchedule() {
        val state = PlayerStateHolder.state.value
        val station = viewModel.allStations.value.firstOrNull { it.id == state.stationId }
        if (station == null) {
            Toast.makeText(requireContext(), "请先在播放页选择电台", Toast.LENGTH_SHORT).show()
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
                1 -> (activity as? MainActivity)?.playStation(station)
                2 -> {
                    // 行级入口不继承全局播放设备，交由弹窗回退到默认设备
                    (activity as? MainActivity)?.openScheduleEditor(station.id, null)
                }
                3 -> viewModel.checkOne(station)
                4 -> confirmDelete(station)
            }
            true
        }
        popup.show()
    }

    private fun confirmDelete(station: RadioStation) {
        MaterialAlertDialogBuilder(requireContext())
            .setMessage("删除电台“${station.name}”？")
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
