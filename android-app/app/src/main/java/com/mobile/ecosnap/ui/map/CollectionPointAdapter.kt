package com.mobile.ecosnap.ui.map

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.mobile.ecosnap.R
import com.mobile.ecosnap.data.model.CollectionPoint
import com.mobile.ecosnap.databinding.ItemCollectionPointBinding
import com.mobile.ecosnap.util.GeoUtils

class CollectionPointAdapter(
    private val onRowClick: (CollectionPoint) -> Unit,
    private val onDetailClick: (CollectionPoint) -> Unit
) : ListAdapter<CollectionPoint, CollectionPointAdapter.PointViewHolder>(DiffCallback) {

    private var selectedPointId: Int? = null

    fun setSelectedPointId(pointId: Int?) {
        if (selectedPointId == pointId) return
        val previousId = selectedPointId
        selectedPointId = pointId

        val oldIndex = currentList.indexOfFirst { it.id == previousId }
        val newIndex = currentList.indexOfFirst { it.id == pointId }
        if (oldIndex >= 0) notifyItemChanged(oldIndex)
        if (newIndex >= 0) notifyItemChanged(newIndex)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PointViewHolder {
        val binding = ItemCollectionPointBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return PointViewHolder(binding)
    }

    override fun onBindViewHolder(holder: PointViewHolder, position: Int) {
        val item = getItem(position)
        holder.bind(item, item.id == selectedPointId)
    }

    inner class PointViewHolder(
        private val binding: ItemCollectionPointBinding
    ) : RecyclerView.ViewHolder(binding.root) {

        fun bind(point: CollectionPoint, isSelected: Boolean) {
            val context = binding.root.context
            binding.ivRadio.setImageResource(
                if (isSelected) R.drawable.bg_radio_selected else R.drawable.bg_radio_unselected
            )
            binding.rowRoot.setBackgroundColor(
                ContextCompat.getColor(
                    context,
                    if (isSelected) R.color.eco_green_soft else R.color.surface_white
                )
            )

            binding.tvName.text = point.name
            binding.tvDistance.text = GeoUtils.formatDistance(point.distanceKm)
            binding.tvAddress.text = point.address ?: "Chưa cập nhật địa chỉ"

            val openNow = point.isOpenNow ?: GeoUtils.isOpenNow(point.openHours)
            when (openNow) {
                true -> {
                    binding.tvOpenStatus.visibility = View.VISIBLE
                    binding.tvOpenStatus.text = context.getString(R.string.map_open_now)
                    binding.tvOpenStatus.setTextColor(
                        ContextCompat.getColor(context, R.color.eco_green_primary)
                    )
                }
                false -> {
                    binding.tvOpenStatus.visibility = View.VISIBLE
                    binding.tvOpenStatus.text = context.getString(R.string.map_closed_now)
                    binding.tvOpenStatus.setTextColor(
                        ContextCompat.getColor(context, R.color.eco_amber)
                    )
                }
                null -> binding.tvOpenStatus.visibility = View.GONE
            }

            binding.tvOpenHours.text = point.openHours ?: "Chưa rõ giờ mở cửa"

            if (point.categories.isNotEmpty()) {
                binding.tvCategoryTags.visibility = View.VISIBLE
                binding.tvCategoryTags.text = point.categories.joinToString("  •  ") { it.name }
            } else {
                binding.tvCategoryTags.visibility = View.GONE
            }

            binding.root.setOnClickListener { onRowClick(point) }
            binding.btnRowDetail.setOnClickListener { onDetailClick(point) }
        }
    }

    private object DiffCallback : DiffUtil.ItemCallback<CollectionPoint>() {
        override fun areItemsTheSame(oldItem: CollectionPoint, newItem: CollectionPoint): Boolean =
            oldItem.id == newItem.id

        override fun areContentsTheSame(oldItem: CollectionPoint, newItem: CollectionPoint): Boolean =
            oldItem == newItem
    }
}
