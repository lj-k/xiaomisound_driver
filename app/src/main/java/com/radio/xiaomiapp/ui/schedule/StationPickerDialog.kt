package com.radio.xiaomiapp.ui.schedule

import android.app.Dialog
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.DialogFragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.radio.xiaomiapp.R
import com.radio.xiaomiapp.core.util.DisplayLabels
import com.radio.xiaomiapp.core.util.StationFilter
import com.radio.xiaomiapp.core.util.StationFilterEngine
import com.radio.xiaomiapp.core.util.TagNormalizer
import com.radio.xiaomiapp.data.entity.RadioStation
import com.radio.xiaomiapp.databinding.SheetStationPickerBinding
import com.radio.xiaomiapp.ui.ScheduleViewModel
import com.radio.xiaomiapp.ui.sources.StationAdapter
import com.radio.xiaomiapp.ui.widgets.NoteChoiceAdapter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 定时任务选台：搜索 + 地区/语言/风格/收藏筛选
 * 0.1.8：风格下拉带就近义词库的小字备注。
 * 版本：0.1.8
 */
class StationPickerDialog : DialogFragment() {

    companion object {
        const val RESULT_KEY = "station_pick_result"
        const val KEY_STATION_ID = "station_id"
        const val KEY_STATION_NAME = "station_name"
    }

    private var _binding: SheetStationPickerBinding? = null
    private val binding get() = _binding!!

    private lateinit var viewModel: ScheduleViewModel
    private lateinit var adapter: StationAdapter
    private var allStations: List<RadioStation> = emptyList()
    private var filter = StationFilter()
    private var renderJob: Job? = null

    private data class PickerChoice(
        val value: String?,
        val label: String,
        val note: String? = null
    )

    private data class DropdownValues(
        val countries: List<PickerChoice>,
        val languages: List<PickerChoice>,
        val genres: List<PickerChoice>
    )

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = SheetStationPickerBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel = ViewModelProvider(requireActivity())[ScheduleViewModel::class.java]

        adapter = StationAdapter(
            pickMode = true,
            onClick = { station ->
                // 使用 FragmentResult 回传，进程/配置重建后仍能正确回填
                parentFragmentManager.setFragmentResult(
                    RESULT_KEY,
                    Bundle().apply {
                        putLong(KEY_STATION_ID, station.id)
                        putString(KEY_STATION_NAME, station.name)
                    }
                )
                dismiss()
            },
            onFavorite = {},
            onMore = { _, _ -> }
        )
        binding.recyclerPick.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerPick.adapter = adapter

        binding.etPickSearch.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) {
                filter = filter.copy(query = s?.toString().orEmpty())
                render()
            }

            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
        })

        binding.pickChipFavorite.setOnClickListener {
            filter = filter.copy(favoritesOnly = !filter.favoritesOnly)
            render()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.stations.collect { stations ->
                    allStations = stations
                    val values = withContext(Dispatchers.Default) { buildDropdownValues(stations) }
                    setupDropdowns(values)
                    render()
                }
            }
        }
    }

    private fun buildDropdownValues(stations: List<RadioStation>): DropdownValues = DropdownValues(
        countries = stations.mapNotNull { TagNormalizer.country(it.country) }
            .distinct().sorted().map { PickerChoice(it, it) },
        languages = stations.flatMap { TagNormalizer.languageTokens(it.language) }
            .distinct().sorted().map { PickerChoice(it, DisplayLabels.language(it)) },
        genres = stations.flatMap { TagNormalizer.genreTokens(it.category, it.tags) }
            .distinct().sorted()
            .map { PickerChoice(it, DisplayLabels.genre(it), TagNormalizer.genreNote(it)) }
    )

    private fun setupDropdowns(values: DropdownValues) {
        bindDropdown(binding.pickFilterRegion, values.countries) { value ->
            filter = filter.copy(country = value); render()
        }
        bindDropdown(binding.pickFilterLanguage, values.languages) { value ->
            filter = filter.copy(language = value); render()
        }
        bindDropdown(binding.pickFilterGenre, values.genres) { value ->
            filter = filter.copy(genre = value); render()
        }
    }

    private fun bindDropdown(
        view: AutoCompleteTextView,
        values: List<PickerChoice>,
        onSelect: (String?) -> Unit
    ) {
        val items = listOf(PickerChoice(null, "全部")) + values
        view.setAdapter(
            NoteChoiceAdapter(requireContext(), items, { it.label }, { it.note })
        )
        view.dropDownWidth = (280 * resources.displayMetrics.density).toInt()
        view.setOnClickListener { view.showDropDown() }
        view.setOnItemClickListener { _, _, position, _ ->
            val value = items.getOrNull(position)?.value
            view.setText(items.getOrNull(position)?.label.orEmpty(), false)
            onSelect(value)
        }
    }

    private fun render() {
        renderJob?.cancel()
        renderJob = viewLifecycleOwner.lifecycleScope.launch {
            val list = withContext(Dispatchers.Default) {
                StationFilterEngine.apply(allStations, filter)
            }
            adapter.submitList(list)
            binding.tvPickCount.text = getString(R.string.filter_result_fmt, list.size)
            binding.tvPickEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            binding.recyclerPick.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
            binding.pickChipFavorite.setBackgroundResource(
                if (filter.favoritesOnly) R.drawable.bg_chip_selected else R.drawable.bg_chip
            )
            binding.pickChipFavorite.setTextColor(
                ContextCompat.getColor(
                    requireContext(),
                    if (filter.favoritesOnly) R.color.white else R.color.text_secondary
                )
            )
        }
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.let { window ->
            val metrics = resources.displayMetrics
            window.setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                (metrics.heightPixels * 0.92).toInt()
            )
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
