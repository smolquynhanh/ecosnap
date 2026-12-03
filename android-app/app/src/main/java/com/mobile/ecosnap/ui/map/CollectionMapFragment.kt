package com.mobile.ecosnap.ui.map

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.google.android.material.chip.Chip
import com.mobile.ecosnap.R
import com.mobile.ecosnap.data.model.CollectionPoint
import com.mobile.ecosnap.databinding.FragmentCollectionMapBinding
import com.mobile.ecosnap.util.ExternalNavigationHelper
import com.mobile.ecosnap.util.MapMarkerFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.overlay.Marker
import java.io.File
import java.util.Locale
import kotlin.coroutines.resume

class CollectionMapFragment : Fragment() {

    private var _binding: FragmentCollectionMapBinding? = null
    private val binding get() = _binding!!

    private val viewModel: MapViewModel by viewModels { MapViewModelFactory() }
    private lateinit var markerFactory: MapMarkerFactory
    private lateinit var adapter: CollectionPointAdapter

    private var isListExpanded = false
    private var suppressSearchCallback = false
    private var locationCancellation: CancellationTokenSource? = null
    private var hasAnimatedInitialCamera = false

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            grants[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentLocation(recenter = true)
        } else {
            Toast.makeText(
                requireContext(),
                "Cần quyền vị trí để định vị điểm thu gom gần bạn nhất",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureOsmdroid()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentCollectionMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        markerFactory = MapMarkerFactory(requireContext())
        setupTopBar()
        setupMapView()
        setupRecyclerView()
        setupBottomActions()
        setupFilterResultListener()
        observeViewModel()

        val initialCategory = arguments?.getString(ARG_INITIAL_CATEGORY)
        viewModel.initialize(initialCategory)

        if (hasLocationPermission()) {
            fetchCurrentLocation(recenter = false)
        } else {
            requestLocationPermissions()
        }
    }

    private fun configureOsmdroid() {
        val appContext = requireContext().applicationContext
        Configuration.getInstance().apply {
            userAgentValue = appContext.packageName
            osmdroidBasePath = File(appContext.filesDir, "osmdroid")
            osmdroidTileCache = File(appContext.cacheDir, "osmdroid/tiles")
        }
    }

    private fun setupTopBar() {
        val showBack = arguments?.getBoolean(ARG_SHOW_BACK_BUTTON, true) ?: true
        binding.btnBack.visibility = if (showBack) View.VISIBLE else View.GONE
        binding.btnBack.setOnClickListener {
            requireActivity().onBackPressedDispatcher.onBackPressed()
        }

        binding.etSearch.doAfterTextChanged { editable ->
            val text = editable?.toString().orEmpty()
            binding.btnClearSearch.visibility = if (text.isNotEmpty()) View.VISIBLE else View.GONE
            if (!suppressSearchCallback) {
                viewModel.onSearchQueryChanged(text)
            }
        }

        binding.etSearch.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                handleSearchSubmit()
                true
            } else {
                false
            }
        }

        binding.btnClearSearch.setOnClickListener {
            binding.etSearch.setText("")
            hideKeyboard()
        }

        binding.btnFilter.setOnClickListener {
            val state = viewModel.uiState.value
            FilterBottomSheetDialogFragment.newInstance(
                categories = state.categories,
                selectedCodes = state.selectedCategoryCodes,
                radiusKm = state.maxRadiusKm,
                openOnly = state.openOnly
            ).show(parentFragmentManager, FilterBottomSheetDialogFragment.TAG)
        }
    }

    private fun setupMapView() {
        binding.mapView.apply {
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            isTilesScaledToDpi = true
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            minZoomLevel = 5.0
            maxZoomLevel = 19.5
            controller.setZoom(14.0)
            controller.setCenter(
                GeoPoint(MapUiState.DEFAULT_LAT, MapUiState.DEFAULT_LNG)
            )
        }

        binding.btnMyLocation.setOnClickListener {
            if (hasLocationPermission()) {
                fetchCurrentLocation(recenter = true)
            } else {
                requestLocationPermissions()
            }
        }

        binding.btnRetryConnection.setOnClickListener {
            viewModel.refresh()
        }
    }

    private fun setupRecyclerView() {
        adapter = CollectionPointAdapter(
            onRowClick = { point ->
                viewModel.onPointClicked(point, openDetailIfAlreadySelected = true)
            },
            onDetailClick = { point ->
                viewModel.onPointClicked(point, openDetailIfAlreadySelected = false)
                showPointDetail(point)
            }
        )
        binding.rvPoints.layoutManager = LinearLayoutManager(requireContext())
        binding.rvPoints.adapter = adapter
    }

    private fun setupBottomActions() {
        binding.dragHandleArea.setOnClickListener {
            isListExpanded = !isListExpanded
            val params = binding.splitGuideline.layoutParams as ConstraintLayout.LayoutParams
            params.guidePercent = if (isListExpanded) 0.28f else 0.50f
            binding.splitGuideline.layoutParams = params
        }

        binding.btnDetails.setOnClickListener {
            viewModel.openSelectedDetail()
        }

        binding.btnDirections.setOnClickListener {
            val selected = viewModel.uiState.value.selectedPoint
            if (selected != null) {
                ExternalNavigationHelper.confirmAndOpenGoogleMaps(requireContext(), selected)
            } else {
                Toast.makeText(
                    requireContext(),
                    "Chưa có điểm thu gom nào được chọn",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        binding.btnResetFiltersEmpty.setOnClickListener {
            suppressSearchCallback = true
            binding.etSearch.setText("")
            suppressSearchCallback = false
            viewModel.resetAllFilters()
        }
    }

    private fun setupFilterResultListener() {
        parentFragmentManager.setFragmentResultListener(
            FilterBottomSheetDialogFragment.RESULT_KEY,
            viewLifecycleOwner
        ) { _, bundle ->
            val codes = bundle.getStringArrayList(FilterBottomSheetDialogFragment.ARG_SELECTED_CODES)
                ?.toSet()
                ?: emptySet()
            val radius = bundle.getDouble(FilterBottomSheetDialogFragment.ARG_RADIUS_KM, -1.0)
                .takeIf { it > 0 }
            val openOnly = bundle.getBoolean(FilterBottomSheetDialogFragment.ARG_OPEN_ONLY, false)
            viewModel.applyFilterOptions(codes, radius, openOnly)
        }
    }

    private fun observeViewModel() {
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    viewModel.uiState.collect { renderState(it) }
                }
                launch {
                    viewModel.events.collect { handleEvent(it) }
                }
            }
        }
    }

    private fun renderState(state: MapUiState) {
        binding.progressBar.visibility = if (state.isLoading) View.VISIBLE else View.GONE
        binding.offlineBanner.visibility = if (state.isOfflineFallback) View.VISIBLE else View.GONE

        if (state.searchQuery != binding.etSearch.text?.toString().orEmpty()) {
            suppressSearchCallback = true
            binding.etSearch.setText(state.searchQuery)
            binding.etSearch.setSelection(state.searchQuery.length)
            suppressSearchCallback = false
        }

        val count = state.points.size
        binding.tvResultsSummary.text = "$count điểm thu gom gần ${state.referenceLabel}"

        adapter.submitList(state.points) {
            adapter.setSelectedPointId(state.selectedPointId)
        }
        adapter.setSelectedPointId(state.selectedPointId)

        val hasSelection = state.selectedPoint != null
        binding.btnDetails.isEnabled = hasSelection
        binding.btnDirections.isEnabled = hasSelection

        val isEmpty = !state.isLoading && state.points.isEmpty()
        binding.emptyState.visibility = if (isEmpty) View.VISIBLE else View.GONE
        binding.rvPoints.visibility = if (isEmpty) View.GONE else View.VISIBLE

        renderFilterBadgeAndChips(state)
        renderMapMarkers(state)
    }

    private fun renderFilterBadgeAndChips(state: MapUiState) {
        val activeCount = state.activeFilterCount
        if (activeCount > 0) {
            binding.tvFilterBadge.visibility = View.VISIBLE
            binding.tvFilterBadge.text = activeCount.toString()
            binding.activeFiltersScroll.visibility = View.VISIBLE
        } else {
            binding.tvFilterBadge.visibility = View.GONE
            binding.activeFiltersScroll.visibility = View.GONE
        }

        binding.activeFilterChips.removeAllViews()
        val categoryMap = state.categories.associateBy { it.code }

        state.selectedCategoryCodes.forEach { code ->
            val label = categoryMap[code]?.name ?: code
            addRemovableFilterChip(label) { viewModel.removeCategoryFilter(code) }
        }
        state.maxRadiusKm?.let { radius ->
            val radiusText = if (radius % 1.0 == 0.0) "${radius.toInt()} km" else "$radius km"
            addRemovableFilterChip("≤ $radiusText") { viewModel.clearRadiusFilter() }
        }
        if (state.openOnly) {
            addRemovableFilterChip(getString(R.string.map_open_now)) {
                viewModel.clearOpenOnlyFilter()
            }
        }
    }

    private fun addRemovableFilterChip(label: String, onRemove: () -> Unit) {
        val chip = Chip(requireContext()).apply {
            text = label
            isCloseIconVisible = true
            setChipBackgroundColorResource(R.color.surface_white)
            setChipStrokeColorResource(R.color.eco_green_primary)
            chipStrokeWidth = resources.displayMetrics.density * 1f
            setTextColor(ContextCompat.getColor(requireContext(), R.color.eco_green_dark))
            setOnCloseIconClickListener { onRemove() }
        }
        binding.activeFilterChips.addView(chip)
    }

    private fun renderMapMarkers(state: MapUiState) {
        val map = binding.mapView
        map.overlays.clear()

        // 1. Marker vị trí người dùng / điểm tham chiếu hiện tại
        val userMarker = Marker(map).apply {
            position = GeoPoint(state.referenceLat, state.referenceLng)
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = markerFactory.userLocationDrawable()
            setInfoWindow(null)
            title = state.referenceLabel
            setOnMarkerClickListener { _, _ ->
                map.controller.animateTo(position)
                true
            }
        }
        map.overlays.add(userMarker)

        // 2. Các điểm thu gom chưa chọn (chấm xanh nhỏ)
        var selectedPoint: CollectionPoint? = null
        state.points.forEach { point ->
            if (point.id == state.selectedPointId) {
                selectedPoint = point
            } else {
                map.overlays.add(createPointMarker(point, isSelected = false))
            }
        }

        // 3. Điểm đang chọn vẽ sau cùng để pill khoảng cách luôn nổi lên trên cùng
        selectedPoint?.let { point ->
            map.overlays.add(createPointMarker(point, isSelected = true))
        }

        if (!hasAnimatedInitialCamera && selectedPoint != null) {
            hasAnimatedInitialCamera = true
            map.controller.setZoom(14.3)
            map.controller.setCenter(GeoPoint(selectedPoint!!.latitude, selectedPoint!!.longitude))
        }

        map.invalidate()
    }

    private fun createPointMarker(point: CollectionPoint, isSelected: Boolean): Marker {
        val map = binding.mapView
        return Marker(map).apply {
            position = GeoPoint(point.latitude, point.longitude)
            setInfoWindow(null)
            if (isSelected) {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                icon = markerFactory.selectedMarkerDrawable(point.distanceKm)
            } else {
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = markerFactory.unselectedMarkerDrawable()
            }
            setOnMarkerClickListener { _, _ ->
                viewModel.onPointClicked(point, openDetailIfAlreadySelected = true)
                scrollListToPoint(point.id)
                true
            }
        }
    }

    private fun scrollListToPoint(pointId: Int) {
        val index = viewModel.uiState.value.points.indexOfFirst { it.id == pointId }
        if (index >= 0) {
            binding.rvPoints.smoothScrollToPosition(index)
        }
    }

    private fun handleEvent(event: MapUiEvent) {
        when (event) {
            is MapUiEvent.AnimateToPoint -> {
                val map = binding.mapView
                val targetZoom = maxOf(map.zoomLevelDouble, event.zoom)
                map.controller.animateTo(
                    GeoPoint(event.point.latitude, event.point.longitude),
                    targetZoom,
                    450L
                )
            }
            is MapUiEvent.AnimateToLocation -> {
                binding.mapView.controller.animateTo(
                    GeoPoint(event.lat, event.lng),
                    event.zoom,
                    450L
                )
            }
            is MapUiEvent.OpenPointDetail -> showPointDetail(event.point)
        }
    }

    private fun showPointDetail(point: CollectionPoint) {
        if (parentFragmentManager.findFragmentByTag(PointDetailBottomSheetDialogFragment.TAG) != null) {
            return
        }
        PointDetailBottomSheetDialogFragment.newInstance(point)
            .show(parentFragmentManager, PointDetailBottomSheetDialogFragment.TAG)
    }

    private fun handleSearchSubmit() {
        hideKeyboard()
        val query = binding.etSearch.text?.toString()?.trim().orEmpty()
        if (query.isEmpty()) return

        val matches = viewModel.uiState.value.points
        if (matches.isNotEmpty()) {
            val first = matches.first()
            viewModel.onPointClicked(first, openDetailIfAlreadySelected = false)
            scrollListToPoint(first.id)
            return
        }

        // Nếu không khớp tên điểm thu gom nào, thử tìm địa chỉ bằng Android Geocoder để dịch chuyển vùng tìm kiếm.
        viewLifecycleOwner.lifecycleScope.launch {
            val resolved = geocodeAddress("$query, Việt Nam") ?: geocodeAddress(query)
            if (resolved != null) {
                val (lat, lng, label) = resolved
                viewModel.updateReferenceLocation(
                    lat = lat,
                    lng = lng,
                    label = label,
                    isUserGps = false,
                    animateMap = true,
                    clearSearchQuery = true
                )
                Toast.makeText(
                    requireContext(),
                    "Đã chuyển vùng tìm kiếm đến: $label",
                    Toast.LENGTH_SHORT
                ).show()
            } else {
                Toast.makeText(
                    requireContext(),
                    "Không tìm thấy điểm thu gom hoặc địa chỉ phù hợp",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private suspend fun geocodeAddress(query: String): Triple<Double, Double, String>? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(requireContext(), Locale.forLanguageTag("vi-VN"))

        return withContext(Dispatchers.IO) {
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocationName(query, 1) { addresses ->
                            val first = addresses.firstOrNull()
                            val result = first?.let {
                                val label = it.thoroughfare ?: it.subAdminArea ?: it.locality ?: query
                                Triple(it.latitude, it.longitude, label)
                            }
                            if (cont.isActive) cont.resume(result)
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    val first = geocoder.getFromLocationName(query, 1)?.firstOrNull()
                    first?.let {
                        val label = it.thoroughfare ?: it.subAdminArea ?: it.locality ?: query
                        Triple(it.latitude, it.longitude, label)
                    }
                }
            }.getOrNull()
        }
    }

    private fun hasLocationPermission(): Boolean {
        val ctx = context ?: return false
        return ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun requestLocationPermissions() {
        locationPermissionLauncher.launch(
            arrayOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }

    @SuppressLint("MissingPermission")
    private fun fetchCurrentLocation(recenter: Boolean) {
        if (!hasLocationPermission()) return
        val ctx = context ?: return

        val fusedClient = LocationServices.getFusedLocationProviderClient(ctx)
        fusedClient.lastLocation
            .addOnSuccessListener { cached ->
                if (!isAdded) return@addOnSuccessListener
                if (cached != null) {
                    applyLocation(cached, recenter)
                } else {
                    requestFreshFusedLocation(recenter)
                }
            }
            .addOnFailureListener {
                if (!isAdded) return@addOnFailureListener
                fallbackSystemLocation(recenter)
            }
    }

    @SuppressLint("MissingPermission")
    private fun requestFreshFusedLocation(recenter: Boolean) {
        if (!hasLocationPermission()) return
        val ctx = context ?: return

        locationCancellation?.cancel()
        val tokenSource = CancellationTokenSource()
        locationCancellation = tokenSource

        LocationServices.getFusedLocationProviderClient(ctx)
            .getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, tokenSource.token)
            .addOnSuccessListener { fresh ->
                if (!isAdded) return@addOnSuccessListener
                if (fresh != null) {
                    applyLocation(fresh, recenter)
                } else {
                    fallbackSystemLocation(recenter)
                }
            }
            .addOnFailureListener {
                if (!isAdded) return@addOnFailureListener
                fallbackSystemLocation(recenter)
            }
    }

    @SuppressLint("MissingPermission")
    private fun fallbackSystemLocation(recenter: Boolean) {
        if (!hasLocationPermission()) return
        val manager = context?.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        val location = providers.firstNotNullOfOrNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
        if (location != null) {
            applyLocation(location, recenter)
        } else if (recenter) {
            val state = viewModel.uiState.value
            binding.mapView.controller.animateTo(
                GeoPoint(state.referenceLat, state.referenceLng),
                14.5,
                450L
            )
            Toast.makeText(
                requireContext(),
                "Chưa lấy được tín hiệu GPS, đang giữ vị trí khu vực Thủ Đức",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun applyLocation(location: Location, recenter: Boolean) {
        viewModel.updateReferenceLocation(
            lat = location.latitude,
            lng = location.longitude,
            label = getString(R.string.map_gps_ref_label),
            isUserGps = true,
            animateMap = recenter
        )
    }

    private fun hideKeyboard() {
        val imm = context?.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
        binding.etSearch.clearFocus()
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.onResume()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.onPause()
    }

    override fun onDestroyView() {
        locationCancellation?.cancel()
        binding.mapView.onDetach()
        super.onDestroyView()
        _binding = null
    }

    companion object {
        private const val ARG_INITIAL_CATEGORY = "arg_initial_category"
        private const val ARG_SHOW_BACK_BUTTON = "arg_show_back_button"

        fun newInstance(
            initialCategoryCode: String? = null,
            showBackButton: Boolean = true
        ): CollectionMapFragment {
            return CollectionMapFragment().apply {
                arguments = Bundle().apply {
                    putString(ARG_INITIAL_CATEGORY, initialCategoryCode)
                    putBoolean(ARG_SHOW_BACK_BUTTON, showBackButton)
                }
            }
        }
    }
}
