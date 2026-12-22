package com.mobile.ecosnap.core.data

import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.model.PageResponse
import com.mobile.ecosnap.core.model.UserSummary
import com.mobile.ecosnap.core.network.NetworkClient
import com.mobile.ecosnap.core.session.SessionManager
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class EcoSnapRepository(
    private val networkClient: NetworkClient,
    private val sessionManager: SessionManager,
    private val api: EcoSnapApiService = networkClient.createService(EcoSnapApiService::class.java),
) {
    suspend fun checkHealth(): ApiResult<HealthResponse> =
        networkClient.safeApiCall { api.health() }

    suspend fun register(email: String, password: String, fullName: String): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall {
            api.register(RegisterRequestDto(email = email.trim().lowercase(), password = password, fullName = fullName.trim()))
        }

    suspend fun confirmEmail(email: String, code: String): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.confirmEmail(ConfirmEmailRequestDto(email.trim().lowercase(), code.trim())) }

    suspend fun resendCode(email: String, purpose: String = "confirm"): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.resendCode(EmailOtpRequestDto(email.trim().lowercase(), purpose)) }

    suspend fun forgotPassword(email: String): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.forgotPassword(EmailOtpRequestDto(email.trim().lowercase(), "reset")) }

    suspend fun resetPassword(email: String, code: String, newPassword: String): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall {
            api.resetPassword(ResetPasswordRequestDto(email.trim().lowercase(), code.trim(), newPassword))
        }

    suspend fun login(identifier: String, password: String): ApiResult<UserSummary> {
        val clean = identifier.trim()
        val req = if (clean.contains("@")) {
            LoginRequestDto(email = clean, password = password)
        } else {
            LoginRequestDto(username = clean, password = password)
        }
        return when (val res = networkClient.safeApiCall { api.login(req) }) {
            is ApiResult.Success -> {
                sessionManager.saveSession(res.data.token, res.data.user)
                ApiResult.Success(res.data.user)
            }
            is ApiResult.Error -> res
        }
    }

    suspend fun logout() {
        runCatching { api.logout() }
        sessionManager.clearSession()
    }

    suspend fun refreshMe(): ApiResult<UserSummary> =
        networkClient.safeApiCall { api.getMe() }.onSuccess { sessionManager.updateUser(it) }

    suspend fun updateProfile(
        fullName: String?,
        phone: String?,
        email: String? = null,
        currentPassword: String? = null,
        newPassword: String? = null,
    ): ApiResult<UserSummary> =
        networkClient.safeApiCall {
            api.updateMe(
                UpdateProfileRequestDto(
                    fullName = fullName,
                    phone = phone,
                    email = email?.trim()?.lowercase(),
                    currentPassword = currentPassword,
                    newPassword = newPassword,
                )
            )
        }.onSuccess { sessionManager.updateUser(it) }

    suspend fun changePassword(
        currentPassword: String,
        newPassword: String,
    ): ApiResult<UserSummary> =
        networkClient.safeApiCall {
            api.updateMe(
                UpdateProfileRequestDto(
                    currentPassword = currentPassword,
                    newPassword = newPassword,
                )
            )
        }.onSuccess { sessionManager.updateUser(it) }

    suspend fun uploadAvatar(jpegFile: File): ApiResult<UserSummary> {
        val part = MultipartBody.Part.createFormData(
            "avatar",
            jpegFile.name,
            jpegFile.asRequestBody("image/jpeg".toMediaType()),
        )
        return networkClient.safeApiCall { api.uploadAvatar(part) }
            .onSuccess { sessionManager.updateUser(it) }
    }

    suspend fun getCategories(): ApiResult<List<WasteCategoryDto>> =
        networkClient.safeApiCall { api.getCategories() }
            .onSuccess { WasteCatalog.syncFromServer(it) }

    suspend fun searchItems(query: String?): ApiResult<List<WasteItemGuideDto>> =
        networkClient.safeApiCall { api.searchItems(query) }

    suspend fun saveScan(
        jpegBytes: ByteArray,
        selectedCategoryCode: String,
        confidence01: Double,
        predictedCategoryCode: String?,
        modelVersion: String,
    ): ApiResult<CreateScanResponse> {
        val imagePart = MultipartBody.Part.createFormData(
            "image",
            "scan_${System.currentTimeMillis()}.jpg",
            jpegBytes.toRequestBody("image/jpeg".toMediaType()),
        )
        val plain = "text/plain".toMediaType()
        return networkClient.safeApiCall {
            api.createScan(
                image = imagePart,
                categoryCode = selectedCategoryCode.toRequestBody(plain),
                confidence = confidence01.toString().toRequestBody(plain),
                modelVersion = modelVersion.toRequestBody(plain),
                confirmed = "true".toRequestBody(plain),
                predictedCategoryCode = predictedCategoryCode?.toRequestBody(plain),
            )
        }.onSuccess { res ->
            sessionManager.currentUser.value?.let { cur ->
                sessionManager.updateUser(
                    cur.copy(
                        totalPoints = res.totalPoints,
                        lifetimePoints = res.lifetimePoints,
                        pointsToday = res.pointsToday,
                        dailyPointsCap = res.dailyPointsCap,
                    )
                )
            }
        }
    }

    suspend fun getScanStats(range: String = "week"): ApiResult<ScanStatsResponse> =
        networkClient.safeApiCall { api.getScanStats(range) }

    suspend fun listScans(page: Int): ApiResult<PageResponse<ScanItemDto>> =
        networkClient.safeApiCall { api.listScans(page) }

    suspend fun deleteScan(id: Long) = networkClient.safeApiCall { api.deleteScan(id) }

    suspend fun submitFeedback(id: Long, code: String) =
        networkClient.safeApiCall { api.submitFeedback(id, CreateFeedbackRequest(code)) }

    suspend fun latestModel() = networkClient.safeApiCall { api.latestModel() }

    suspend fun nearbyPartners(plantId: Long, lat: Double, lng: Double) =
        networkClient.safeApiCall { api.nearbyPartners(plantId, lat, lng) }

    suspend fun pointHistory(page: Int) = networkClient.safeApiCall { api.pointHistory(page) }

    suspend fun getCollectionPoints(lat: Double?, lng: Double?): ApiResult<List<CollectionPointDto>> =
        when (val res = networkClient.safeApiCall { api.getCollectionPoints(lat, lng) }) {
            is ApiResult.Success -> ApiResult.Success(res.data.collectionPoints)
            is ApiResult.Error -> res
        }

    suspend fun suggestCollectionPoint(req: SuggestCollectionPointRequest): ApiResult<SuggestedCollectionPointDto> =
        networkClient.safeApiCall { api.suggestCollectionPoint(req) }

    suspend fun getRewardPlants(): ApiResult<PlantsListResponse> =
        networkClient.safeApiCall { api.getRewardPlants() }.onSuccess { res ->
            sessionManager.currentUser.value?.let { cur ->
                sessionManager.updateUser(cur.copy(totalPoints = res.userTotalPoints))
            }
        }

    suspend fun getPlantDetail(plantId: Long): ApiResult<PlantDetailResponse> =
        networkClient.safeApiCall { api.getPlantDetail(plantId) }.onSuccess { res ->
            sessionManager.currentUser.value?.let { cur ->
                sessionManager.updateUser(cur.copy(totalPoints = res.userTotalPoints))
            }
        }

    suspend fun createRedemption(plantId: Long, partnerId: Long?): ApiResult<CreateRedemptionResponse> =
        networkClient.safeApiCall { api.createRedemption(CreateRedemptionRequest(plantId, partnerId)) }
            .onSuccess { res ->
                sessionManager.currentUser.value?.let { cur ->
                    sessionManager.updateUser(cur.copy(totalPoints = res.totalPoints))
                }
            }

    suspend fun listMyRedemptions(page: Int) =
        networkClient.safeApiCall { api.listMyRedemptions(page = page) }

    suspend fun getRedemptionByCode(code: String): ApiResult<RedemptionContractDto> =
        networkClient.safeApiCall { api.getRedemptionByCode(code.trim().uppercase()) }

    suspend fun cancelRedemption(id: Long): ApiResult<CancelRedemptionResponse> =
        networkClient.safeApiCall { api.cancelRedemption(id) }.onSuccess { res ->
            sessionManager.currentUser.value?.let { cur ->
                sessionManager.updateUser(cur.copy(totalPoints = res.totalPoints))
            }
        }

    suspend fun getPartnerSummary(): ApiResult<PartnerStationSummaryDto> =
        networkClient.safeApiCall { api.getPartnerSummary() }

    suspend fun getPartnerStats(): ApiResult<PartnerStatsDto> =
        networkClient.safeApiCall { api.getPartnerStats() }

    suspend fun getPartnerPlantsSummary(): ApiResult<List<PartnerPlantStockSummaryDto>> =
        networkClient.safeApiCall { api.getPartnerPlantsSummary() }

    suspend fun updatePartnerPlant(plantId: Long, req: UpsertPlantCatalogRequest): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.updatePartnerPlant(plantId, req) }

    suspend fun proposePartnerPlant(req: ProposePlantRequest): ApiResult<PlantProposalResponse> =
        networkClient.safeApiCall { api.proposePartnerPlant(req) }

    suspend fun listPartnerPlants(): ApiResult<List<PartnerPlantOptionDto>> =
        networkClient.safeApiCall { api.listPartnerPlants() }

    suspend fun listPartnerInventory(status: String? = null, plantId: Long? = null) =
        networkClient.safeApiCall { collectPages { api.listPartnerInventory(status, plantId, page = it) } }

    suspend fun addPartnerPlantItems(plantId: Long, barcodes: List<String>): ApiResult<AddPlantItemsResponse> =
        networkClient.safeApiCall { api.addPartnerPlantItems(AddPlantItemsRequest(plantId, barcodes = barcodes)) }

    suspend fun generatePartnerPlantItems(plantId: Long, quantity: Int): ApiResult<AddPlantItemsResponse> =
        networkClient.safeApiCall { api.addPartnerPlantItems(AddPlantItemsRequest(plantId, quantity = quantity)) }

    suspend fun markPlantItemStatus(itemId: Long, status: String): ApiResult<UpdatePlantItemStatusResponse> =
        networkClient.safeApiCall { api.updatePartnerItemStatus(itemId, UpdatePlantItemStatusRequest(status)) }

    suspend fun listAdminFeedbacks(
        status: String?,
        onlyUntrained: Boolean = false,
        page: Int = 1,
        limit: Int = 50,
    ): ApiResult<PageResponse<ScanFeedbackDto>> =
        networkClient.safeApiCall { api.listAdminFeedbacks(status, onlyUntrained, page, limit) }

    suspend fun reviewAdminFeedback(id: Long, approve: Boolean, verifiedCode: String?): ApiResult<ScanFeedbackDto> =
        networkClient.safeApiCall {
            api.reviewAdminFeedback(id, ReviewFeedbackRequest(if (approve) "approved" else "rejected", verifiedCode))
        }

    /** Tải gói ZIP (ảnh theo thư mục nhãn + manifest.csv) của các mẫu đã duyệt, chưa dùng để train. */
    suspend fun downloadFeedbackDataset(dest: java.io.File, onlyUntrained: Boolean = true): ApiResult<java.io.File> =
        networkClient.safeApiCall {
            api.exportFeedbackDataset(onlyUntrained).use { body ->
                dest.parentFile?.mkdirs()
                body.byteStream().use { input -> dest.outputStream().use { input.copyTo(it) } }
            }
            dest
        }

    suspend fun markFeedbackTrained(report: MarkTrainedRequest) =
        networkClient.safeApiCall { api.markFeedbackTrained(report) }

    suspend fun listPartnerRedemptions(status: String? = null, q: String? = null) =
        networkClient.safeApiCall { collectPages { api.listPartnerRedemptions(status, q?.takeIf { it.isNotBlank() }, page = it) } }

    suspend fun checkPartnerQr(qrToken: String): ApiResult<QrCheckResponse> =
        networkClient.safeApiCall { api.checkPartnerQr(qrToken.trim().uppercase()) }

    suspend fun verifyPartnerRedemption(qrToken: String, barcode: String): ApiResult<VerifyRedemptionResponse> =
        networkClient.safeApiCall {
            api.verifyPartnerRedemption(VerifyRedemptionRequest(qrToken.trim().uppercase(), barcode.trim()))
        }

    suspend fun listPartnerStaff(): ApiResult<List<PartnerStaffDto>> =
        networkClient.safeApiCall { api.listPartnerStaff() }

    suspend fun createPartnerStaff(req: CreatePartnerStaffRequest): ApiResult<PartnerStaffDto> =
        networkClient.safeApiCall { api.createPartnerStaff(req) }

    suspend fun updatePartnerStaffStatus(userId: Long, isActive: Boolean): ApiResult<PartnerStaffDto> =
        networkClient.safeApiCall { api.updatePartnerStaffStatus(userId, ToggleActiveRequest(isActive)) }

    suspend fun getAdminStats(): ApiResult<AdminDashboardStatsDto> =
        networkClient.safeApiCall { api.getAdminStats() }

    suspend fun listAdminUsers(q: String? = null, role: String? = null) =
        networkClient.safeApiCall {
            collectPages { api.listAdminUsers(role = role, q = q?.takeIf { it.isNotBlank() }, page = it) }
        }

    suspend fun adminUpdateUser(userId: Long, req: AdminUserFullUpdateRequest): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.adminUpdateUser(userId, req) }

    suspend fun listAdminPartners(): ApiResult<List<AdminPartnerItemDto>> =
        networkClient.safeApiCall { api.listAdminPartners() }

    suspend fun getAdminPartnerInventory(partnerId: Long): ApiResult<List<PartnerPlantStockDto>> =
        networkClient.safeApiCall { api.getAdminPartnerInventory(partnerId) }

    suspend fun createAdminPartner(req: CreatePartnerRequest): ApiResult<AdminPartnerItemDto> =
        networkClient.safeApiCall { api.createAdminPartner(req) }

    suspend fun updateAdminPartner(partnerId: Long, req: UpdatePartnerInfoRequest): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.updateAdminPartner(partnerId, req) }

    suspend fun deleteAdminPartner(partnerId: Long): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.deleteAdminPartner(partnerId) }

    suspend fun listAdminPlants(): ApiResult<List<AdminPlantItemDto>> =
        networkClient.safeApiCall { api.listAdminPlants() }

    suspend fun createAdminPlant(req: CreatePlantRequest): ApiResult<AdminPlantItemDto> =
        networkClient.safeApiCall { api.createAdminPlant(req) }

    suspend fun updateAdminPlant(plantId: Long, req: UpsertPlantCatalogRequest): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.updateAdminPlant(plantId, req) }

    suspend fun deleteAdminPlant(plantId: Long): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.deleteAdminPlant(plantId) }

    suspend fun approveAdminPlant(plantId: Long): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.approveAdminPlant(plantId) }

    suspend fun rejectAdminPlant(plantId: Long, note: String?): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.rejectAdminPlant(plantId, ReviewPlantRequest(note)) }

    suspend fun listAdminCollectionPoints(status: String? = "pending"): ApiResult<List<AdminCollectionPointDto>> =
        networkClient.safeApiCall { api.listAdminCollectionPoints(status) }

    suspend fun reviewAdminCollectionPoint(id: Long, status: String): ApiResult<SuggestedCollectionPointDto> =
        networkClient.safeApiCall { api.reviewAdminCollectionPoint(id, ReviewDecisionRequest(status)) }

    suspend fun deleteAdminCollectionPoint(id: Long): ApiResult<MessageResponseDto> =
        networkClient.safeApiCall { api.deleteAdminCollectionPoint(id) }

    suspend fun getAdminEmailLog(): ApiResult<List<EmailLogItemDto>> =
        networkClient.safeApiCall { api.getAdminEmailLog() }
}

// Inventory dialogs, printing and local filters require the full matching result.
internal suspend fun <T> collectPages(fetch: suspend (Int) -> PageResponse<T>): List<T> {
    val rows = mutableListOf<T>()
    var page = 1
    do {
        val result = fetch(page)
        check(result.page == page && result.limit > 0)
        rows.addAll(result.items)
        if (result.items.isEmpty() || page.toLong() * result.limit >= result.total) break
        page++
    } while (true)
    return rows
}
