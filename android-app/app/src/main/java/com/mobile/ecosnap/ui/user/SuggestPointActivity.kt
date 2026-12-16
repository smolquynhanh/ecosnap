package com.mobile.ecosnap.ui.user

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.widget.doAfterTextChanged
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
import com.mobile.ecosnap.core.util.GeocodedPlace
import com.mobile.ecosnap.core.util.MapGeocoder
import com.mobile.ecosnap.databinding.ActivitySuggestPointBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.osmdroid.events.MapListener
import org.osmdroid.events.ScrollEvent
import org.osmdroid.events.ZoomEvent
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.overlay.CopyrightOverlay
import java.util.Locale
import kotlin.math.hypot

class SuggestPointActivity : BaseActivity<ActivitySuggestPointBinding>(
    bindingInflater = ActivitySuggestPointBinding::inflate,
    requireAuthentication = true,
) {
    private data class HoursPreset(
        val label: String,
        val openH: Int,
        val openM: Int,
        val closeH: Int,
        val closeM: Int,
    )

    private val hoursPresets = listOf(
        HoursPreset("07:00 – 19:00", 7, 0, 19, 0),
        HoursPreset("08:00 – 17:00", 8, 0, 17, 0),
        HoursPreset("08:00 – 21:00", 8, 0, 21, 0),
        HoursPreset("Mở 24/7", 0, 0, 23, 59),
    )

    private val leadingHouseTokenRegex =
        Regex("""^\s*((?:số\s+|so\s+)?\d+[A-Za-z0-9/\-]*)\b""", RegexOption.IGNORE_CASE)

    private var openHour = 7
    private var openMinute = 0
    private var closeHour = 19
    private var closeMinute = 0
    private var syncingPresetChips = false

    private var suppressAddressWatcher = false
    private var hasVerifiedCurrentInput = false
    private var pinMovedSinceLastResolve = true
    private var lastResolvedMapAddress: String? = null

    private var isLocationConfirmed = false
    private var confirmedLat = 0.0
    private var confirmedLng = 0.0
    private var confirmedAddress = ""
    private var reverseGeocodeJob: Job? = null

    private val locationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants.values.any { it }) {
            moveToMyLocation()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)

        val rawLat = intent.getDoubleExtra("lat", 10.7769)
        val rawLng = intent.getDoubleExtra("lng", 106.7009)
        val start = if (isInsideVietnam(rawLat, rawLng)) {
            GeoPoint(rawLat, rawLng)
        } else {
            GeoPoint(10.7769, 106.7009)
        }

        binding.map.setTileSource(TileSourceFactory.MAPNIK)
        binding.map.setMultiTouchControls(true)
        binding.map.overlays.add(CopyrightOverlay(this).apply { setTextSize(10) })
        binding.map.controller.setZoom(16.0)
        binding.map.controller.setCenter(start)

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var draggedByUser = false

        binding.map.setOnTouchListener { v, event ->
            if (isLocationConfirmed) {
                // Khoá bản đồ sau khi đã xác nhận để tránh trượt tay làm lệch ghim khi cuộn trang
                return@setOnTouchListener true
            }
            v.parent.requestDisallowInterceptTouchEvent(
                event.action != MotionEvent.ACTION_UP && event.action != MotionEvent.ACTION_CANCEL
            )
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x
                    downY = event.y
                    draggedByUser = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!draggedByUser && hypot(event.x - downX, event.y - downY) > touchSlop) {
                        draggedByUser = true
                        hasVerifiedCurrentInput = true
                        pinMovedSinceLastResolve = true
                        lastResolvedMapAddress = null
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (draggedByUser) {
                        draggedByUser = false
                        reverseGeocodeCurrentPin(fillSearchAddressIfBlank = true)
                    }
                }
            }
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

        setupAddressVerificationControls()
        setupOpeningHoursPickers()
        setupWasteCategoryChips()

        binding.btnMyLocation.setDebouncedClickListener { moveToMyLocation() }
        binding.btnSubmit.setDebouncedClickListener { submitSuggestion() }
    }

    private fun setupAddressVerificationControls() {
        // Đồng bộ chiều cao & cạnh trên/dưới của nút "Xác thực" khớp 100% với khung viền trắng của ô nhập địa chỉ
        binding.rowAddressSearch.viewTreeObserver.addOnPreDrawListener {
            val boxHeight = binding.etAddress.height
            if (boxHeight > 0) {
                var topInRow = 0
                var cur: View? = binding.etAddress
                while (cur != null && cur !== binding.rowAddressSearch) {
                    topInRow += cur.top
                    cur = cur.parent as? View
                }
                val lp = binding.btnVerifyAddress.layoutParams as LinearLayout.LayoutParams
                if (lp.height != boxHeight || lp.topMargin != topInRow) {
                    lp.height = boxHeight
                    lp.topMargin = topInRow
                    binding.btnVerifyAddress.layoutParams = lp
                    return@addOnPreDrawListener false
                }
            }
            true
        }

        binding.etAddress.doAfterTextChanged {
            if (suppressAddressWatcher) return@doAfterTextChanged
            binding.tilAddress.error = null
            hasVerifiedCurrentInput = false
            lastResolvedMapAddress = null
            if (isLocationConfirmed) {
                unlockConfirmedLocation()
            }
        }
        binding.etAddressDetail.doAfterTextChanged {
            binding.tilAddressDetail.error = null
        }
        binding.etAddress.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                verifyAddressOnMap(promptToConfirmHint = false)
                true
            } else {
                false
            }
        }
        binding.btnVerifyAddress.setDebouncedClickListener {
            verifyAddressOnMap(promptToConfirmHint = false)
        }
        binding.btnConfirmLocation.setDebouncedClickListener {
            onConfirmLocationClicked()
        }
        binding.btnChangeLocation.setDebouncedClickListener {
            unlockConfirmedLocation()
        }
    }

    private fun setupOpeningHoursPickers() {
        // Khoá hoàn toàn nhập tay từ bàn phím cho 2 ô giờ mở cửa / đóng cửa
        binding.etOpenTime.keyListener = null
        binding.etCloseTime.keyListener = null

        hoursPresets.forEachIndexed { index, preset ->
            binding.chipsHoursPreset.addView(
                Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                    id = View.generateViewId()
                    text = preset.label
                    isCheckable = true
                    isChecked = index == 0
                    tag = index
                }
            )
        }

        binding.chipsHoursPreset.setOnCheckedStateChangeListener { group, checkedIds ->
            if (syncingPresetChips) return@setOnCheckedStateChangeListener
            val chipId = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            val idx = group.findViewById<Chip>(chipId)?.tag as? Int ?: return@setOnCheckedStateChangeListener
            val preset = hoursPresets[idx]
            openHour = preset.openH
            openMinute = preset.openM
            closeHour = preset.closeH
            closeMinute = preset.closeM
            renderSelectedTimes()
        }

        val openClick = View.OnClickListener {
            hideKeyboard()
            showWheelTimePicker("Chọn giờ mở cửa", openHour, openMinute) { h, m ->
                openHour = h
                openMinute = m
                renderSelectedTimes()
                syncPresetSelectionWithCurrentTimes()
            }
        }
        val closeClick = View.OnClickListener {
            hideKeyboard()
            showWheelTimePicker("Chọn giờ đóng cửa", closeHour, closeMinute) { h, m ->
                closeHour = h
                closeMinute = m
                renderSelectedTimes()
                syncPresetSelectionWithCurrentTimes()
            }
        }

        binding.etOpenTime.setOnClickListener(openClick)
        binding.tilOpenTime.setOnClickListener(openClick)
        binding.tilOpenTime.setStartIconOnClickListener(openClick)

        binding.etCloseTime.setOnClickListener(closeClick)
        binding.tilCloseTime.setOnClickListener(closeClick)
        binding.tilCloseTime.setStartIconOnClickListener(closeClick)

        renderSelectedTimes()
    }

    private fun setupWasteCategoryChips() {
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
    }

    private fun renderSelectedTimes() {
        binding.etOpenTime.setText(formatHm(openHour, openMinute))
        binding.etCloseTime.setText(formatHm(closeHour, closeMinute))
    }

    private fun syncPresetSelectionWithCurrentTimes() {
        val matchedIndex = hoursPresets.indexOfFirst {
            it.openH == openHour && it.openM == openMinute &&
                it.closeH == closeHour && it.closeM == closeMinute
        }
        syncingPresetChips = true
        if (matchedIndex == -1) {
            binding.chipsHoursPreset.clearCheck()
        } else {
            val chip = binding.chipsHoursPreset.getChildAt(matchedIndex) as? Chip
            chip?.isChecked = true
        }
        syncingPresetChips = false
    }

    private fun showWheelTimePicker(
        title: String,
        initialHour: Int,
        initialMinute: Int,
        onPicked: (hour: Int, minute: Int) -> Unit,
    ) {
        val density = resources.displayMetrics.density
        val pad = (16 * density).toInt()

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(pad, pad, pad, pad / 2)
        }

        val hourPicker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 23
            displayedValues = Array(24) { h -> String.format(Locale.US, "%02d giờ", h) }
            value = initialHour.coerceIn(0, 23)
            wrapSelectorWheel = true
            descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
        }

        val separator = TextView(this).apply {
            text = ":"
            textSize = 22f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(pad, 0, pad, 0)
        }

        val minutePicker = NumberPicker(this).apply {
            minValue = 0
            maxValue = 59
            displayedValues = Array(60) { m -> String.format(Locale.US, "%02d phút", m) }
            value = initialMinute.coerceIn(0, 59)
            wrapSelectorWheel = true
            descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
        }

        row.addView(hourPicker)
        row.addView(separator)
        row.addView(minutePicker)

        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(row)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Chọn") { _, _ ->
                onPicked(hourPicker.value, minutePicker.value)
            }
            .show()
    }

    private fun verifyAddressOnMap(promptToConfirmHint: Boolean) {
        hideKeyboard()
        binding.tilAddress.error = null
        binding.tvError.visible(false)

        val query = binding.etAddress.text?.toString()?.trim().orEmpty()
        if (query.length < 3) {
            binding.tilAddress.error = "Nhập địa chỉ cụ thể hơn (>= 3 ký tự) để tìm"
            return
        }

        reverseGeocodeJob?.cancel()
        binding.btnVerifyAddress.isEnabled = false
        binding.btnVerifyAddress.text = "Tìm…"

        lifecycleScope.launch {
            val places = MapGeocoder.search(this@SuggestPointActivity, query)
            binding.btnVerifyAddress.isEnabled = true
            binding.btnVerifyAddress.text = "Tìm"

            when {
                places.isEmpty() -> {
                    hasVerifiedCurrentInput = true
                    lastResolvedMapAddress = query
                    pinMovedSinceLastResolve = false
                    binding.tvResolvedAddress.text =
                        "Không tìm thấy tự động trên bản đồ. Bạn có thể tự kéo ghim rồi xác nhận, hoặc bỏ qua xác nhận và nhập tay ở ô bên dưới."
                    binding.tvResolvedAddress.visible(true)
                }
                places.size == 1 -> {
                    applyGeocodedPlace(places.first(), originalQuery = query, updateAddressField = false)
                    if (promptToConfirmHint) {
                        binding.tvResolvedAddress.text =
                            "📍 Đã định vị: ${lastResolvedMapAddress ?: places.first().displayName}\nKiểm tra lại ghim và bấm 'Xác nhận địa điểm trên bản đồ' để tự điền ô địa chỉ cụ thể."
                    }
                }
                else -> {
                    val labels = places.map { it.displayName }.toTypedArray()
                    MaterialAlertDialogBuilder(this@SuggestPointActivity)
                        .setTitle("Chọn địa điểm trên bản đồ")
                        .setItems(labels) { _, which ->
                            applyGeocodedPlace(places[which], originalQuery = query, updateAddressField = true)
                        }
                        .setNegativeButton("Đóng", null)
                        .show()
                }
            }
        }
    }

    private fun applyGeocodedPlace(place: GeocodedPlace, originalQuery: String?, updateAddressField: Boolean) {
        unlockConfirmedLocation()
        val enrichedAddress = mergeHouseNumberIfMissing(originalQuery, place.displayName)
        hasVerifiedCurrentInput = true
        pinMovedSinceLastResolve = false
        lastResolvedMapAddress = enrichedAddress

        if (updateAddressField) {
            setAddressSilently(enrichedAddress)
        }
        val pt = GeoPoint(place.latitude, place.longitude)
        binding.map.controller.setZoom(17.5)
        binding.map.controller.animateTo(pt)
        binding.tvCoords.text = String.format(Locale.US, "Vị trí ghim: %.5f, %.5f", pt.latitude, pt.longitude)

        binding.tvResolvedAddress.text =
            "📍 Định vị bản đồ: $enrichedAddress\nBấm 'Xác nhận địa điểm trên bản đồ' để tự động điền thông tin địa điểm cụ thể."
        binding.tvResolvedAddress.visible(true)
    }

    private fun onConfirmLocationClicked() {
        hideKeyboard()
        binding.tilAddress.error = null
        binding.tilAddressDetail.error = null
        binding.tvError.visible(false)

        val typedAddress = binding.etAddress.text?.toString()?.trim().orEmpty()
        if (typedAddress.isNotEmpty() && !hasVerifiedCurrentInput) {
            // Nếu vừa gõ địa chỉ mà chưa bấm Xác thực, định vị ghim trước để tránh chốt nhầm vị trí cũ
            verifyAddressOnMap(promptToConfirmHint = true)
            return
        }

        val center = binding.map.mapCenter
        val cachedResolved = lastResolvedMapAddress?.takeIf { it.isNotBlank() && !pinMovedSinceLastResolve }
        if (cachedResolved != null) {
            if (typedAddress.isEmpty()) {
                setAddressSilently(cachedResolved)
            }
            lockConfirmedLocationAndAutofillDetail(cachedResolved, center.latitude, center.longitude)
            return
        }

        binding.btnConfirmLocation.isEnabled = false
        binding.btnConfirmLocation.text = "Đang lấy địa chỉ từ bản đồ…"
        lifecycleScope.launch {
            val reversed = MapGeocoder.reverse(this@SuggestPointActivity, center.latitude, center.longitude)
            binding.btnConfirmLocation.isEnabled = true
            binding.btnConfirmLocation.text = "Xác nhận địa điểm trên bản đồ"

            val fullAddress = when {
                !reversed.isNullOrBlank() && typedAddress.isNotEmpty() ->
                    mergeHouseNumberIfMissing(typedAddress, reversed)
                !reversed.isNullOrBlank() -> reversed
                typedAddress.isNotEmpty() -> typedAddress
                else -> null
            }

            if (fullAddress.isNullOrBlank()) {
                binding.tilAddressDetail.error =
                    "Không lấy được địa chỉ từ bản đồ – bạn có thể nhập tay thông tin địa điểm cụ thể tại đây"
                binding.scroll.smoothScrollTo(0, binding.tilAddressDetail.top)
                return@launch
            }

            lastResolvedMapAddress = fullAddress
            pinMovedSinceLastResolve = false
            hasVerifiedCurrentInput = true
            if (typedAddress.isEmpty()) {
                setAddressSilently(fullAddress)
            }
            lockConfirmedLocationAndAutofillDetail(fullAddress, center.latitude, center.longitude)
        }
    }

    private fun lockConfirmedLocationAndAutofillDetail(fullAddress: String, lat: Double, lng: Double) {
        isLocationConfirmed = true
        confirmedAddress = fullAddress
        confirmedLat = lat
        confirmedLng = lng

        binding.etAddress.isEnabled = false
        binding.btnVerifyAddress.isEnabled = false
        binding.btnMyLocation.isEnabled = false
        binding.tvResolvedAddress.visible(false)
        binding.btnConfirmLocation.visible(false)

        binding.tvConfirmedLocation.text = String.format(
            Locale.US,
            "Đã xác nhận địa điểm (%.5f, %.5f)",
            lat,
            lng,
        )
        binding.boxLocationConfirmed.visible(true)

        // Tự động điền lại ô "Thông tin địa điểm cụ thể" theo đúng vị trí vừa xác nhận trên bản đồ
        binding.etAddressDetail.setText(fullAddress)
        binding.etAddressDetail.setSelection(fullAddress.length)
        binding.tilAddressDetail.error = null
        binding.tilAddressDetail.helperText =
            "Đã tự động điền từ bản đồ (có thể bổ sung thêm tầng, cổng, vị trí đặt thùng nếu cần)"
    }

    private fun unlockConfirmedLocation() {
        isLocationConfirmed = false
        binding.etAddress.isEnabled = true
        binding.btnVerifyAddress.isEnabled = true
        binding.btnMyLocation.isEnabled = true
        binding.boxLocationConfirmed.visible(false)
        binding.btnConfirmLocation.visible(true)
        binding.tilAddressDetail.helperText =
            "Chưa xác nhận trên bản đồ – hãy xác nhận ở trên để tự điền, hoặc nhập tay địa chỉ cụ thể"
    }

    private fun reverseGeocodeCurrentPin(fillSearchAddressIfBlank: Boolean) {
        val c = binding.map.mapCenter
        val lat = c.latitude
        val lng = c.longitude
        reverseGeocodeJob?.cancel()
        reverseGeocodeJob = lifecycleScope.launch {
            val addr = MapGeocoder.reverse(this@SuggestPointActivity, lat, lng) ?: return@launch
            if (isLocationConfirmed) return@launch
            lastResolvedMapAddress = addr
            pinMovedSinceLastResolve = false
            if (fillSearchAddressIfBlank && binding.etAddress.text.isNullOrBlank()) {
                setAddressSilently(addr)
                hasVerifiedCurrentInput = true
            }
            binding.tvResolvedAddress.text =
                "📍 Vị trí ghim hiện tại: $addr\nBấm 'Xác nhận địa điểm trên bản đồ' để tự điền ô địa chỉ cụ thể."
            binding.tvResolvedAddress.visible(true)
        }
    }

    private fun mergeHouseNumberIfMissing(typedQuery: String?, resolvedDisplayName: String): String {
        val houseToken = typedQuery?.let { leadingHouseTokenRegex.find(it)?.groupValues?.getOrNull(1)?.trim() }
            ?.takeIf { it.isNotEmpty() }
            ?: return resolvedDisplayName

        val normalizedResolved = resolvedDisplayName.lowercase(Locale.ROOT)
        val normalizedToken = houseToken.lowercase(Locale.ROOT)
        if (normalizedResolved.startsWith(normalizedToken) || normalizedResolved.contains("$normalizedToken ")) {
            return resolvedDisplayName
        }
        return "$houseToken, $resolvedDisplayName"
    }

    private fun setAddressSilently(value: String) {
        suppressAddressWatcher = true
        binding.etAddress.setText(value)
        binding.etAddress.setSelection(value.length)
        suppressAddressWatcher = false
    }

    private fun updatePinnedCoords() {
        val c = binding.map.mapCenter
        binding.tvCoords.text = String.format(Locale.US, "Vị trí ghim: %.5f, %.5f", c.latitude, c.longitude)
    }

    @SuppressLint("MissingPermission")
    private fun moveToMyLocation() {
        if (isLocationConfirmed) unlockConfirmedLocation()
        val ok = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!ok) {
            locationPermissionLauncher.launch(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
            )
            return
        }
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                loc?.let {
                    val target = GeoPoint(it.latitude, it.longitude)
                    hasVerifiedCurrentInput = true
                    pinMovedSinceLastResolve = true
                    lastResolvedMapAddress = null
                    binding.map.controller.setZoom(17.5)
                    binding.map.controller.animateTo(target)
                    lifecycleScope.launch {
                        val addr = MapGeocoder.reverse(this@SuggestPointActivity, target.latitude, target.longitude)
                        if (!addr.isNullOrBlank() && !isLocationConfirmed) {
                            lastResolvedMapAddress = addr
                            pinMovedSinceLastResolve = false
                            setAddressSilently(addr)
                            hasVerifiedCurrentInput = true
                            binding.tvResolvedAddress.text =
                                "📍 Vị trí GPS của bạn: $addr\nBấm 'Xác nhận địa điểm trên bản đồ' để tự điền ô địa chỉ cụ thể."
                            binding.tvResolvedAddress.visible(true)
                        }
                    }
                }
            }
    }

    private fun submitSuggestion() {
        hideKeyboard()
        binding.tilName.error = null
        binding.tilAddress.error = null
        binding.tilAddressDetail.error = null
        binding.tvError.visible(false)

        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val detailText = binding.etAddressDetail.text?.toString()?.trim().orEmpty()
        val selectedCodes = (0 until binding.chipsTypes.childCount)
            .map { binding.chipsTypes.getChildAt(it) as Chip }
            .filter { it.isChecked }
            .map { it.tag as String }

        if (name.length < 3) {
            binding.tilName.error = "Đặt tên địa điểm rõ ràng (>= 3 ký tự)"
            binding.scroll.smoothScrollTo(0, binding.tilName.top)
            return
        }

        // Nếu không xác nhận trên bản đồ thì bắt buộc người dùng phải nhập tay ô "Thông tin địa điểm cụ thể"
        if (!isLocationConfirmed && detailText.length < 5) {
            binding.tilAddressDetail.error =
                "Bạn chưa xác nhận vị trí trên bản đồ – vui lòng nhập tay thông tin địa điểm cụ thể (>= 5 ký tự)"
            binding.scroll.smoothScrollTo(0, binding.tilAddressDetail.top)
            return
        }

        if (selectedCodes.isEmpty()) {
            binding.tvError.text = "Chọn ít nhất một loại rác tiếp nhận."
            binding.tvError.visible(true)
            return
        }

        val finalLat: Double
        val finalLng: Double
        val effectiveFullAddress: String
        if (isLocationConfirmed) {
            finalLat = confirmedLat
            finalLng = confirmedLng
            effectiveFullAddress = detailText.ifEmpty { confirmedAddress }
        } else {
            val currentCenter = binding.map.mapCenter
            finalLat = currentCenter.latitude
            finalLng = currentCenter.longitude
            effectiveFullAddress = detailText
        }

        val opensAtStr = formatHm(openHour, openMinute)
        val closesAtStr = formatHm(closeHour, closeMinute)

        binding.btnSubmit.isEnabled = false
        binding.btnSubmit.text = "Đang gửi…"

        lifecycleScope.launch {
            val res = container.ecoRepository.suggestCollectionPoint(
                SuggestCollectionPointRequest(
                    name = name,
                    address = effectiveFullAddress.take(255),
                    latitude = finalLat,
                    longitude = finalLng,
                    opensAt = opensAtStr,
                    closesAt = closesAtStr,
                    openDays = "1,2,3,4,5,6,7",
                    description = effectiveFullAddress.takeIf { it.length > 255 },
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

    private fun formatHm(hour: Int, minute: Int): String =
        String.format(Locale.US, "%02d:%02d", hour, minute)

    private fun isInsideVietnam(lat: Double, lng: Double): Boolean =
        lat in 8.0..23.6 && lng in 102.0..110.0

    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager ?: return
        val focus = currentFocus ?: binding.root
        imm.hideSoftInputFromWindow(focus.windowToken, 0)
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
