package com.mobile.ecosnap.ui.map

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.chip.Chip
import com.mobile.ecosnap.R
import com.mobile.ecosnap.data.model.WasteCategory
import com.mobile.ecosnap.databinding.BottomSheetMapFilterBinding
import java.io.Serializable

class FilterBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private var _binding: BottomSheetMapFilterBinding? = null
    private val binding get() = _binding!!

    private var categories: List<WasteCategory> = emptyList()
    private val selectedCodes = mutableSetOf<String>()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetMapFilterBinding.inflate(inflater, container, false)
        return binding.root
    }

    @Suppress("UNCHECKED_CAST", "DEPRECATION")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        categories = (arguments?.getSerializable(ARG_CATEGORIES) as? ArrayList<WasteCategory>)
            ?: emptyList()
        val initialSelected = arguments?.getStringArrayList(ARG_SELECTED_CODES).orEmpty()
        selectedCodes.clear()
        selectedCodes.addAll(initialSelected)

        val initialRadius = arguments?.getDouble(ARG_RADIUS_KM, -1.0)?.takeIf { it > 0 }
        val initialOpenOnly = arguments?.getBoolean(ARG_OPEN_ONLY, false) ?: false

        populateCategoryChips()
        selectRadiusChip(initialRadius)
        binding.switchOpenOnly.isChecked = initialOpenOnly

        binding.btnCloseFilter.setOnClickListener { dismiss() }
        binding.btnResetFilter.setOnClickListener {
            selectedCodes.clear()
            for (i in 0 until binding.chipGroupCategories.childCount) {
                (binding.chipGroupCategories.getChildAt(i) as? Chip)?.isChecked = false
            }
            binding.chipRadiusAll.isChecked = true
            binding.switchOpenOnly.isChecked = false
        }

        binding.btnApplyFilter.setOnClickListener {
            val radius = when (binding.chipGroupRadius.checkedChipId) {
                R.id.chipRadius3 -> 3.0
                R.id.chipRadius5 -> 5.0
                R.id.chipRadius10 -> 10.0
                else -> -1.0
            }
            parentFragmentManager.setFragmentResult(
                RESULT_KEY,
                Bundle().apply {
                    putStringArrayList(ARG_SELECTED_CODES, ArrayList(selectedCodes))
                    putDouble(ARG_RADIUS_KM, radius)
                    putBoolean(ARG_OPEN_ONLY, binding.switchOpenOnly.isChecked)
                }
            )
            dismiss()
        }
    }

    private fun populateCategoryChips() {
        binding.chipGroupCategories.removeAllViews()
        categories.forEach { category ->
            val chip = Chip(
                requireContext(),
                null,
                com.google.android.material.R.attr.chipStyle
            ).apply {
                text = category.name
                isCheckable = true
                isChecked = category.code in selectedCodes
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        selectedCodes.add(category.code)
                    } else {
                        selectedCodes.remove(category.code)
                    }
                }
            }
            binding.chipGroupCategories.addView(chip)
        }
    }

    private fun selectRadiusChip(radiusKm: Double?) {
        val targetId = when (radiusKm) {
            3.0 -> R.id.chipRadius3
            5.0 -> R.id.chipRadius5
            10.0 -> R.id.chipRadius10
            else -> R.id.chipRadiusAll
        }
        binding.chipGroupRadius.check(targetId)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "FilterBottomSheet"
        const val RESULT_KEY = "map_filter_result"
        const val ARG_CATEGORIES = "arg_categories"
        const val ARG_SELECTED_CODES = "arg_selected_codes"
        const val ARG_RADIUS_KM = "arg_radius_km"
        const val ARG_OPEN_ONLY = "arg_open_only"

        fun newInstance(
            categories: List<WasteCategory>,
            selectedCodes: Set<String>,
            radiusKm: Double?,
            openOnly: Boolean
        ): FilterBottomSheetDialogFragment {
            return FilterBottomSheetDialogFragment().apply {
                arguments = Bundle().apply {
                    putSerializable(ARG_CATEGORIES, ArrayList(categories) as Serializable)
                    putStringArrayList(ARG_SELECTED_CODES, ArrayList(selectedCodes))
                    putDouble(ARG_RADIUS_KM, radiusKm ?: -1.0)
                    putBoolean(ARG_OPEN_ONLY, openOnly)
                }
            }
        }
    }
}
