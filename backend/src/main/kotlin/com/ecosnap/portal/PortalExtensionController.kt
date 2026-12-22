package com.ecosnap.portal

import com.ecosnap.security.AuthenticatedUser
import jakarta.validation.Valid
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1")
class PortalExtensionController(
    private val service: PortalExtensionService,
) {
    @GetMapping("/rewards/plants/{id}")
    fun getPlantDetail(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
    ): PlantDetailResponse = service.getPlantDetail(user.id, id)

    @GetMapping("/rewards/redemptions/by-code/{code}")
    fun getRedemptionByCode(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable code: String,
    ): RedemptionContractDto = service.getRedemptionByCode(user, code)

    @GetMapping("/partner/summary")
    fun getPartnerSummary(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) partnerId: Long?,
    ): PartnerStationSummaryDto = service.getPartnerStationSummary(user, partnerId)

    @GetMapping("/partner/stats")
    fun getPartnerStats(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) partnerId: Long?,
    ): PartnerStatsDto = service.getPartnerStats(user, partnerId)

    @GetMapping("/partner/plants/summary")
    fun getPartnerPlantsSummary(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) partnerId: Long?,
    ): List<PartnerPlantStockSummaryDto> = service.listPartnerPlantStockSummary(user, partnerId)

    @PostMapping("/partner/plants/proposals")
    fun proposePlant(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody req: ProposePlantRequest,
    ): PlantProposalResponse = service.proposePlant(user, req)

    @PutMapping("/partner/plants/{id}")
    fun updatePlantByPartnerManager(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
        @RequestBody req: UpsertPlantCatalogRequest,
    ): SimpleOkResponse = service.updatePlantByManager(user, id, req)

    @GetMapping("/admin/stats")
    fun getAdminStats(): AdminDashboardStatsDto = service.getAdminStats()

    @GetMapping("/admin/email-log")
    fun getEmailLog(): List<EmailLogItemDto> = service.getEmailLogs()

    @PutMapping("/admin/users/{id}")
    fun adminUpdateUser(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
        @RequestBody req: AdminUserFullUpdateRequest,
    ): SimpleOkResponse = service.adminUpdateUser(admin.id, id, req)

    @PostMapping("/admin/partners/{id}/managers")
    fun issuePartnerManager(
        @PathVariable id: Long,
        @Valid @RequestBody req: IssuePartnerManagerRequest,
    ): SimpleOkResponse = service.issuePartnerManagerAccount(id, req)

    @PutMapping("/admin/partners/{id}")
    fun updatePartner(
        @PathVariable id: Long,
        @RequestBody req: UpdatePartnerInfoRequest,
    ): SimpleOkResponse = service.updatePartnerStation(id, req)

    @DeleteMapping("/admin/partners/{id}")
    fun deletePartner(@PathVariable id: Long): SimpleOkResponse = service.deletePartnerStation(id)

    @PutMapping("/admin/plants/{id}")
    fun updatePlantFull(
        @PathVariable id: Long,
        @RequestBody req: UpsertPlantCatalogRequest,
    ): SimpleOkResponse = service.updatePlantFull(id, req)

    @DeleteMapping("/admin/plants/{id}")
    fun deletePlant(@PathVariable id: Long): SimpleOkResponse = service.deleteOrArchivePlant(id)

    @PostMapping("/admin/plants/{id}/approve")
    fun approvePlant(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
    ): SimpleOkResponse = service.approvePlant(admin.id, id)

    @PostMapping("/admin/plants/{id}/reject")
    fun rejectPlant(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
        @Valid @RequestBody(required = false) req: ReviewPlantRequest?,
    ): SimpleOkResponse = service.rejectPlant(admin.id, id, req?.note)

    @DeleteMapping("/admin/collection-points/{id}")
    fun deleteCollectionPoint(@PathVariable id: Long): SimpleOkResponse = service.deleteCollectionPoint(id)
}
