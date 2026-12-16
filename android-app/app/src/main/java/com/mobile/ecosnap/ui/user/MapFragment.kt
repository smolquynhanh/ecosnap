package com.mobile.ecosnap.ui.user

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.chip.Chip
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.data.CollectionPointDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.CollectionPointCardBinder
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.snack
import com.mobile.ecosnap.databinding.FragmentMapBinding
import com.mobile.ecosnap.databinding.ItemPointBinding
import kotlinx.coroutines.launch
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.overlay.CopyrightOverlay
import org.osmdroid.views.overlay.Marker

class MapFragment : Fragment() {
    private var _b: FragmentMapBinding? = null
    private val b get() = _b!!

    private val container by lazy { requireContext().appContainer }
    private lateinit var state: StateViewHelper
    private lateinit var adapter: SimpleBindingAdapter<CollectionPointDto, ItemPointBinding>

    private var myLocation: GeoPoint? = null
    private var filterCode: String? = null
    private var allPoints: List<CollectionPointDto> = emptyList()
    private val hcmcCenter = GeoPoint(10.7769, 106.7009)

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            locateUserAndLoad()
        } else {
            _b?.root?.snack("Chưa cấp quyền vị trí – hiển thị theo trung tâm TP.HCM.")
            loadPoints()
        }
    }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentMapBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        state = StateViewHelper(b.state, b.rvPoints)
        b.map.setTileSource(TileSourceFactory.MAPNIK)
        b.map.setMultiTouchControls(true)
        b.map.zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        b.map.controller.setZoom(12.5)
        b.map.controller.setCenter(hcmcCenter)

        adapter = SimpleBindingAdapter(ItemPointBinding::inflate) { ib, p, _ ->
            CollectionPointCardBinder.bind(
                ib = ib,
                name = p.name,
                address = p.address,
                lat = p.latitude,
                lng = p.longitude,
                hours = p.openHours,
                distanceKm = p.distanceKm,
                categoryCodes = p.categories.map { it.code },
                description = p.description,
            )
            ib.root.setOnClickListener {
                b.map.controller.animateTo(GeoPoint(p.latitude, p.longitude), 16.0, 600L)
            }
        }
        b.rvPoints.layoutManager = LinearLayoutManager(requireContext())
        b.rvPoints.adapter = adapter

        val filterOptions = listOf<Pair<String?, String>>(null to "Tất cả") +
            WasteCatalog.all.map { it.code to it.name }
        filterOptions.forEach { (code, label) ->
            b.chipsFilter.addView(
                Chip(requireContext(), null, com.google.android.material.R.attr.chipStyle).apply {
                    id = View.generateViewId()
                    text = label
                    isCheckable = true
                    isChecked = code == null
                    setEnsureMinTouchTargetSize(true)
                    setOnCheckedChangeListener { _, checked ->
                        if (checked) {
                            filterCode = code
                            renderFilteredPoints()
                        }
                    }
                }
            )
        }

        b.fabLocate.setOnClickListener { checkLocationAndLoad() }
        b.btnSuggest.setOnClickListener {
            val center = myLocation ?: b.map.mapCenter.let { GeoPoint(it.latitude, it.longitude) }
            startActivity(
                Intent(requireContext(), SuggestPointActivity::class.java)
                    .putExtra("lat", center.latitude)
                    .putExtra("lng", center.longitude)
            )
        }

        checkLocationAndLoad()
    }

    private fun checkLocationAndLoad() {
        val ctx = requireContext()
        val hasPerm = ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasPerm) {
            locateUserAndLoad()
        } else {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun locateUserAndLoad() {
        state.loading("Đang tìm vị trí của bạn…")
        val cts = CancellationTokenSource()
        var completed = false

        fun onDone(loc: android.location.Location?) {
            if (completed || _b == null) return
            completed = true
            if (loc != null) {
                myLocation = GeoPoint(loc.latitude, loc.longitude)
                b.map.controller.animateTo(myLocation, 13.8, 600L)
                b.tvSub.text = "Sắp xếp theo khoảng cách từ vị trí của bạn"
            } else {
                b.tvSub.text = "Không lấy được GPS – tính từ trung tâm TP.HCM"
            }
            loadPoints()
        }

        val client = LocationServices.getFusedLocationProviderClient(requireActivity())
        client.getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, cts.token)
            .addOnSuccessListener { loc ->
                if (loc != null) onDone(loc)
                else client.lastLocation.addOnCompleteListener { onDone(it.result) }
            }
            .addOnFailureListener { onDone(null) }

        b.root.postDelayed({
            if (!completed) {
                cts.cancel()
                client.lastLocation.addOnCompleteListener { t -> onDone(if (t.isSuccessful) t.result else null) }
            }
        }, 4000L)
    }

    private fun loadPoints() {
        if (_b == null) return
        state.loading("Đang tải điểm thu gom…")
        val center = myLocation ?: hcmcCenter
        viewLifecycleOwner.lifecycleScope.launch {
            when (val res = container.ecoRepository.getCollectionPoints(center.latitude, center.longitude)) {
                is ApiResult.Success -> {
                    allPoints = res.data
                    if (_b != null) renderFilteredPoints()
                }
                is ApiResult.Error -> _b?.let { state.error(res.message) { loadPoints() } }
            }
        }
    }

    private fun renderFilteredPoints() {
        val list = allPoints.filter { pt ->
            filterCode == null || pt.categories.any { it.code == filterCode }
        }
        adapter.submit(list)
        if (list.isEmpty()) {
            state.empty(
                title = "Chưa có điểm phù hợp",
                message = "Thử chọn loại rác khác hoặc đề xuất một điểm thu gom mới cho cộng đồng nhé!",
                icon = R.drawable.ic_place,
                action = "Đề xuất điểm",
            ) { b.btnSuggest.performClick() }
        } else {
            state.hide()
        }

        b.map.overlays.clear()
        // Ghi công OpenStreetMap theo điều khoản dùng dữ liệu OSM; đẩy lên trên phần bảng danh sách đang đè lên bản đồ
        b.map.overlays.add(
            CopyrightOverlay(requireContext()).apply {
                setTextSize(10)
                setOffset(resources.getDimensionPixelSize(R.dimen.sp_2), resources.getDimensionPixelSize(R.dimen.sp_6))
            }
        )
        list.forEach { p ->
            b.map.overlays.add(
                Marker(b.map).apply {
                    position = GeoPoint(p.latitude, p.longitude)
                    title = p.name
                    snippet = "${p.address.orEmpty()}<br/>${p.openHours.orEmpty()}"
                    subDescription = p.categories.joinToString(", ") { it.name }
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                }
            )
        }
        myLocation?.let { loc ->
            b.map.overlays.add(
                Marker(b.map).apply {
                    position = loc
                    title = "Bạn đang ở đây"
                    icon = ContextCompat.getDrawable(requireContext(), R.drawable.ic_my_location)?.mutate()?.apply {
                        setTint(0xFF1565C0.toInt())
                    }
                    setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                }
            )
        }
        b.map.invalidate()
    }

    override fun onResume() {
        super.onResume()
        _b?.map?.onResume()
    }

    override fun onPause() {
        _b?.map?.onPause()
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden && allPoints.isNotEmpty()) loadPoints()
    }

    override fun onDestroyView() {
        b.map.onDetach()
        super.onDestroyView()
        _b = null
    }
}
