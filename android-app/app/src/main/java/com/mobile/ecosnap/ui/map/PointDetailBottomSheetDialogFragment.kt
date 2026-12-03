package com.mobile.ecosnap.ui.map

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.core.content.ContextCompat
import coil.load
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import com.google.android.material.tabs.TabLayout
import com.mobile.ecosnap.R
import com.mobile.ecosnap.data.model.CollectionPoint
import com.mobile.ecosnap.databinding.BottomSheetPointDetailBinding
import com.mobile.ecosnap.databinding.ItemDetailWasteCategoryBinding
import com.mobile.ecosnap.util.ExternalNavigationHelper
import com.mobile.ecosnap.util.GeoUtils

class PointDetailBottomSheetDialogFragment : BottomSheetDialogFragment() {

    private var _binding: BottomSheetPointDetailBinding? = null
    private val binding get() = _binding!!

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = BottomSheetPointDetailBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onStart() {
        super.onStart()
        val sheet = (dialog as? BottomSheetDialog)
            ?.findViewById<View>(com.google.android.material.R.id.design_bottom_sheet)
        sheet?.let {
            BottomSheetBehavior.from(it).apply {
                state = BottomSheetBehavior.STATE_EXPANDED
                skipCollapsed = true
            }
        }
    }

    @Suppress("DEPRECATION")
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val point = arguments?.getSerializable(ARG_POINT) as? CollectionPoint ?: run {
            dismiss()
            return
        }

        bindHeader(point)
        bindOverviewTab(point)
        bindWasteTypesTab(point)
        setupTabs()

        binding.btnClose.setOnClickListener { dismiss() }
        binding.btnDetailDirections.setOnClickListener {
            ExternalNavigationHelper.confirmAndOpenGoogleMaps(requireContext(), point)
        }
    }

    private fun bindHeader(point: CollectionPoint) {
        binding.tvDetailName.text = point.name
        binding.tvDetailDistance.text = GeoUtils.formatDistance(point.distanceKm)
        binding.tvHazardousBadge.visibility =
            if (point.acceptsHazardousWaste) View.VISIBLE else View.GONE

        if (!point.imageUrl.isNullOrBlank()) {
            binding.ivPointPhoto.load(point.imageUrl) {
                crossfade(true)
                placeholder(R.drawable.bg_point_placeholder)
                error(R.drawable.bg_point_placeholder)
            }
        } else {
            binding.ivPointPhoto.setImageResource(R.drawable.bg_point_placeholder)
        }
    }

    private fun bindOverviewTab(point: CollectionPoint) {
        val addressText = point.address ?: "Chưa cập nhật địa chỉ"
        binding.tvDetailAddress.text = addressText
        binding.btnCopyAddress.setOnClickListener {
            val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Địa chỉ EcoSnap", addressText))
            Toast.makeText(requireContext(), R.string.map_copied_address, Toast.LENGTH_SHORT).show()
        }

        val openNow = point.isOpenNow ?: GeoUtils.isOpenNow(point.openHours)
        when (openNow) {
            true -> {
                binding.tvDetailOpenStatus.visibility = View.VISIBLE
                binding.tvDetailOpenStatus.text = getString(R.string.map_open_now)
                binding.tvDetailOpenStatus.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.eco_green_primary)
                )
            }
            false -> {
                binding.tvDetailOpenStatus.visibility = View.VISIBLE
                binding.tvDetailOpenStatus.text = getString(R.string.map_closed_now)
                binding.tvDetailOpenStatus.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.eco_amber)
                )
            }
            null -> binding.tvDetailOpenStatus.visibility = View.GONE
        }

        binding.tvDetailOpenHours.text = point.openHours?.let { "• $it" } ?: "• Chưa rõ giờ mở cửa"

        if (!point.phone.isNullOrBlank()) {
            binding.rowPhone.visibility = View.VISIBLE
            binding.tvDetailPhone.text = point.phone
            binding.rowPhone.setOnClickListener {
                val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${point.phone}"))
                startActivity(dialIntent)
            }
        } else {
            binding.rowPhone.visibility = View.GONE
        }

        binding.tvDetailDescription.text = point.description
            ?: "Điểm thu gom rác tái chế liên kết EcoSnap. Vui lòng phân loại sạch trước khi mang đến."
    }

    private fun bindWasteTypesTab(point: CollectionPoint) {
        binding.containerWasteTypes.removeAllViews()
        val inflater = LayoutInflater.from(requireContext())

        if (point.categories.isEmpty()) {
            val itemBinding = ItemDetailWasteCategoryBinding.inflate(
                inflater,
                binding.containerWasteTypes,
                false
            )
            itemBinding.tvCategoryName.text = "Rác tái chế tổng hợp"
            itemBinding.tvCategoryGroup.text = "Tái chế"
            itemBinding.tvDisposalGuide.text = "Liên hệ trực tiếp điểm thu gom để biết danh mục chi tiết."
            binding.containerWasteTypes.addView(itemBinding.root)
            return
        }

        point.categories.forEach { category ->
            val itemBinding = ItemDetailWasteCategoryBinding.inflate(
                inflater,
                binding.containerWasteTypes,
                false
            )
            itemBinding.tvCategoryName.text = category.name

            if (category.isHazardous) {
                itemBinding.tvCategoryGroup.text = "Nguy hại"
                itemBinding.tvCategoryGroup.setBackgroundColor(
                    ContextCompat.getColor(requireContext(), R.color.eco_danger_soft)
                )
                itemBinding.tvCategoryGroup.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.eco_danger)
                )
            } else {
                itemBinding.tvCategoryGroup.text = GeoUtils.groupLabel(category.officialGroup)
                itemBinding.tvCategoryGroup.setBackgroundColor(
                    ContextCompat.getColor(requireContext(), R.color.eco_green_soft)
                )
                itemBinding.tvCategoryGroup.setTextColor(
                    ContextCompat.getColor(requireContext(), R.color.eco_green_dark)
                )
            }

            itemBinding.tvDisposalGuide.text = category.disposalGuide
                ?: "Phân loại sạch, để ráo trước khi mang đến điểm thu gom."
            binding.containerWasteTypes.addView(itemBinding.root)
        }
    }

    private fun setupTabs() {
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                val showOverview = tab.position == 0
                binding.containerOverview.visibility = if (showOverview) View.VISIBLE else View.GONE
                binding.containerWasteTypes.visibility = if (showOverview) View.GONE else View.VISIBLE
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit
            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    companion object {
        const val TAG = "PointDetailBottomSheet"
        private const val ARG_POINT = "arg_point"

        fun newInstance(point: CollectionPoint): PointDetailBottomSheetDialogFragment {
            return PointDetailBottomSheetDialogFragment().apply {
                arguments = Bundle().apply {
                    putSerializable(ARG_POINT, point)
                }
            }
        }
    }
}
