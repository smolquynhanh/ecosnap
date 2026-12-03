package com.ecosnap.reward

import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.security.AuthenticatedUser
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/rewards")
class RewardController(
    private val rewardService: RewardService,
) {

    @GetMapping("/plants")
    fun listPlants(@AuthenticationPrincipal user: AuthenticatedUser): PlantsListResponse =
        rewardService.listPlants(user.id)

    @GetMapping("/partners")
    fun listPartners(
        @RequestParam(name = "plant_id", required = false) plantId: Long?,
        @RequestParam(required = false) lat: Double?,
        @RequestParam(required = false) lng: Double?,
        @RequestParam(name = "radius_km", required = false) radiusKm: Double?,
    ): List<PartnerLocationDto> {
        if (plantId != null && plantId <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PLANT_ID", "plant_id phải là số nguyên dương")
        }
        return rewardService.listPartners(plantId, lat, lng, radiusKm)
    }

    @PostMapping("/redemptions")
    fun createRedemption(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody request: CreateRedemptionRequest,
    ): ResponseEntity<CreateRedemptionResponse> {
        val plantId = request.plantId?.takeIf { it > 0 }
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PLANT_ID", "Thiếu hoặc sai plant_id")
        if (request.partnerId != null && request.partnerId <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PARTNER_ID", "partner_id không hợp lệ")
        }
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(rewardService.createRedemption(user.id, plantId, request.partnerId))
    }

    @GetMapping("/redemptions")
    fun listRedemptions(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(required = false) status: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<RedemptionListItemDto> =
        rewardService.listRedemptions(user.id, status, page, limit)

    @GetMapping("/redemptions/{id}")
    fun getRedemptionDetail(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
    ): RedemptionDetailDto {
        if (id <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID", "ID phiếu đổi thưởng không hợp lệ")
        }
        return rewardService.getRedemptionDetail(user.id, id)
    }

    @PostMapping("/redemptions/{id}/cancel")
    fun cancelRedemption(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
    ): CancelRedemptionResponse {
        if (id <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID", "ID phiếu đổi thưởng không hợp lệ")
        }
        return rewardService.cancelRedemption(user.id, id)
    }

    @GetMapping("/points/history")
    fun listPointHistory(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<PointTransactionDto> =
        rewardService.listPointHistory(user.id, page, limit)
}
