package com.mobile.ecosnap.ui.user

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.data.SuggestCollectionPointRequest
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivitySuggestPointBinding
import kotlinx.coroutines.launch
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.CopyrightOverlay
import java.util.Locale

class SuggestPointActivity : BaseActivity<ActivitySuggestPointBinding>(
    bindingInflater = ActivitySuggestPointBinding::inflate,
    requireAuthentication = true,
) {
    @SuppressLint("ClickableViewAccessibility")
    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        val start = GeoPoint(intent.getDoubleExtra("lat", 10.7769), intent.getDoubleExtra("lng", 106.7009))

        binding.map.setTileSource(TileSourceFactory.MAPNIK)
        binding.map.setMultiTouchControls(true)
        binding.map.overlays.add(CopyrightOverlay(this).apply { setTextSize(10) })
        binding.map.controller.setZoom(16.0)
        binding.map.controller.setCenter(start)
        binding.map.setOnTouchListener { v, event ->
            v.parent.requestDisallowInterceptTouchEvent(
                event.action != MotionEvent.ACTION_UP && event.action != MotionEvent.ACTION_CANCEL
            )
            false
        }
        binding.map.addMapListener(object : MapListener {
            override fun onScroll(event: ScrollEvent?): Boolean {
                updatePinnedCoords()
                return false
            }
            override fun onZoom(event: ZoomEvent?): Boolean {
                updatePinnedCoords()
                return false
            }
        })
        updatePinnedCoords()

        WasteCatalog.all.forEach { w ->
            binding.chipsTypes.addView(
                Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                    id = View.generateViewId()
                    text = w.name
                    isCheckable = true
                    tag = w.code
                    chipMinHeight = 46f * resources.displayMetrics.density
                }
            )
        }

        binding.btnMyLocation.setDebouncedClickListener { moveToMyLocation() }
        binding.btnSubmit.setDebouncedClickListener { submitSuggestion() }
    }

    private fun updatePinnedCoords() {
        val c = binding.map.mapCenter
        binding.tvCoords.text = String.format(Locale.US, "Vị trí ghim: %.5f, %.5f", c.latitude, c.longitude)
    }

    @SuppressLint("MissingPermission")
    private fun moveToMyLocation() {
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 107)
            return
        }
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                loc?.let { binding.map.controller.animateTo(GeoPoint(it.latitude, it.longitude)) }
            }
    }

    private fun submitSuggestion() {
        binding.tilName.error = null
        binding.tilAddress.error = null
        binding.tvError.visible(false)

        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val address = binding.etAddress.text?.toString()?.trim().orEmpty()
        val selectedCodes = (0 until binding.chipsTypes.childCount)
            .map { binding.chipsTypes.getChildAt(it) as Chip }
            .filter { it.isChecked }
            .map { it.tag as String }

        if (name.length < 3) {
            binding.tilName.error = "Đặt tên địa điểm rõ ràng (>= 3 ký tự)"
            return
        }
        if (address.isEmpty()) {
            binding.tilAddress.error = "Nhập địa chỉ điểm thu gom"
            return
        }
        if (selectedCodes.isEmpty()) {
            binding.tvError.text = "Chọn ít nhất một loại rác tiếp nhận."
            binding.tvError.visible(true)
            return
        }

        val c = binding.map.mapCenter
        val hoursNote = binding.etHours.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
        binding.btnSubmit.isEnabled = false
        binding.btnSubmit.text = "Đang gửi…"

        lifecycleScope.launch {
            val res = container.ecoRepository.suggestCollectionPoint(
                SuggestCollectionPointRequest(
                    name = name,
                    address = address,
                    latitude = c.latitude,
                    longitude = c.longitude,
                    description = hoursNote?.let { "Giờ hoạt động: $it" },
                    categoryCodes = selectedCodes,
                )
            )
            when (res) {
                is ApiResult.Success -> {
                    MaterialAlertDialogBuilder(this@SuggestPointActivity)
                        .setTitle("Đã gửi đề xuất!")
                        .setMessage("Cảm ơn bạn đã đóng góp điểm thu gom \"${res.data.name}\". Điểm sẽ xuất hiện trên bản đồ sau khi Quản trị viên duyệt.")
                        .setCancelable(false)
                        .setPositiveButton("Tuyệt vời") { _, _ -> finish() }
                        .show()
                }
                is ApiResult.Error -> {
                    binding.btnSubmit.isEnabled = true
                    binding.btnSubmit.text = "Gửi đề xuất"
                    binding.tvError.text = res.message
                    binding.tvError.visible(true)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        binding.map.onResume()
    }

    override fun onPause() {
        binding.map.onPause()
        super.onPause()
    }
}
