package com.ecosnap.portal

import com.ecosnap.reward.PartnerLocationDto
import com.ecosnap.scan.ClassChartStatDto
import com.ecosnap.scan.DailyChartStatDto
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size
import java.time.LocalDateTime

data class PlantDetailResponse(
    val id: Long,
    val code: String,
    val name: String,
    val characteristics: String,
    val benefits: String,
    val care: String,
    val imageUrl: String?,
    val pointsRequired: Int,
    val availableStock: Long,
    val userTotalPoints: Int,
    val partners: List<PartnerLocationDto>,
)

data class RedemptionContractDto(
    val id: Long,
    val code: String,
    val userId: Long,
    val customerName: String,
    val customerEmail: String,
    val plantId: Long,
    val plantName: String,
    val plantImageUrl: String?,
    val partnerId: Long?,
    val shopName: String?,
    val shopAddress: String?,
    val pointsSpent: Int,
    val status: String,
    val createdAt: LocalDateTime,
    val expiresAt: LocalDateTime,
    val redeemedAt: LocalDateTime?,
    val receiptNo: String?,
    val plantBarcode: String?,
    val issuedByName: String?,
    val plantStockLeft: Long?,
)

data class PartnerStationSummaryDto(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
    val phone: String?,
    val staffRole: String,
    val redeemedToday: Long,
    val totalRedeemed: Long,
    val availablePlants: Long,
    val lowStock: Long,
    val pendingRedemptions: Long,
)

data class PartnerStatsDto(
    val redeemedToday: Long,
    val redeemedWeek: Long,
    val redeemedMonth: Long,
    val totalRedeemed: Long,
    val uniqueCustomers: Long,
    val pendingRedemptions: Long,
    val availablePlants: Long,
    val damagedPlants: Long,
    /** 14 ngày gần nhất, đủ cả ngày không có đơn */
    val daily: List<PartnerDailyStatDto>,
    val byPlant: List<PartnerPlantStatDto>,
)

data class PartnerDailyStatDto(
    val date: String,
    val redeemed: Int,
)

data class PartnerPlantStatDto(
    val plantId: Long,
    val name: String,
    val redeemed: Long,
    val available: Long,
    val damaged: Long,
    val pending: Long,
)

data class PartnerPlantStockSummaryDto(
    val id: Long,
    val code: String,
    val name: String,
    val imageUrl: String?,
    val pointsCost: Int,
    val stock: Long,
    val available: Long,
    val damagedCount: Long,
    val redeemedCount: Long,
    val characteristics: String,
    val benefits: String,
    val care: String,
    val active: Boolean,
    /** approved | pending: cây do chính tiệm đề xuất, đang chờ Admin duyệt */
    val approvalStatus: String = "approved",
)

data class AdminDashboardStatsDto(
    val totalUsers: Long,
    val newUsersWeek: Long,
    val scansToday: Long,
    val scansWeek: Long,
    val pointsAwarded: Long,
    val redemptionsTotal: Long,
    val redemptionsRedeemed: Long,
    val pendingPoints: Long,
    val approvedPoints: Long,
    val pendingFeedbacks: Long,
    val byClass: List<ClassChartStatDto>,
    val daily: List<DailyChartStatDto>,
    val model: ModelQualityDto,
)

/**
 * Chất lượng model ƯỚC TÍNH từ hành vi người dùng (30 ngày gần nhất): một lượt quét được tính là
 * "AI đoán sai" khi người dùng đổi sang nhóm khác với dự đoán. Người dùng chấp nhận kết quả chưa chắc là đúng,
 * nên đây là cận trên của độ chính xác thật; số chính xác thật chỉ có khi train (metrics.json).
 */
data class ModelQualityDto(
    val activeVersion: String?,
    val windowDays: Int,
    val scans: Long,
    val corrected: Long,
    /** Tỷ lệ người dùng đồng ý với AI (0..1), null nếu chưa có lượt quét */
    val agreementRate: Double?,
    val byClass: List<ClassAccuracyDto>,
    val versions: List<ModelVersionQualityDto>,
    val feedbackPending: Long,
    val feedbackApprovedUntrained: Long,
)

data class ClassAccuracyDto(
    val classCode: String,
    val className: String,
    val color: String,
    val scans: Long,
    val corrected: Long,
    val agreementRate: Double?,
)

data class ModelVersionQualityDto(
    val version: String,
    val isActive: Boolean,
    val scans: Long,
    val corrected: Long,
    val agreementRate: Double?,
)

data class AdminUserFullUpdateRequest(
    val role: String? = null,
    val isLocked: Boolean? = null,
    val points: Int? = null,
    val partnerId: Long? = null,
    val staffRole: String? = null,
)

data class IssuePartnerManagerRequest(
    @field:NotBlank(message = "Thiếu username")
    val username: String,
    @field:NotBlank(message = "Thiếu email")
    @field:Email(message = "Email không hợp lệ")
    val email: String,
    @field:NotBlank(message = "Thiếu mật khẩu")
    @field:Size(min = 6, max = 100)
    val password: String,
    val fullName: String? = null,
)

data class UpdatePartnerInfoRequest(
    val name: String? = null,
    val address: String? = null,
    val phone: String? = null,
    val isActive: Boolean? = null,
    val managerUsername: String? = null,
    val managerEmail: String? = null,
    val managerPassword: String? = null,
    val managerFullName: String? = null,
)

data class UpsertPlantCatalogRequest(
    val code: String? = null,
    val name: String? = null,
    val pointsCost: Int? = null,
    val characteristics: String? = null,
    val benefits: String? = null,
    val care: String? = null,
    val imageUrl: String? = null,
    val active: Boolean? = null,
)

data class EmailLogItemDto(
    val id: Long,
    val email: String,
    val purpose: String,
    val code: String,
    val subject: String,
    val body: String,
    val createdAt: LocalDateTime,
    val expiresAt: LocalDateTime,
    val used: Boolean,
)

data class SimpleOkResponse(val ok: Boolean = true, val message: String)

data class ProposePlantRequest(
    @field:NotBlank(message = "Tên cây không được để trống")
    @field:Size(min = 2, max = 100, message = "Tên cây gồm 2–100 ký tự")
    val name: String = "",
    val pointsCost: Int? = null,
    val characteristics: String? = null,
    val benefits: String? = null,
    val care: String? = null,
    @field:Size(max = 500, message = "Đường dẫn ảnh tối đa 500 ký tự")
    val imageUrl: String? = null,
)

data class ReviewPlantRequest(
    @field:Size(max = 500, message = "Ghi chú tối đa 500 ký tự")
    val note: String? = null,
)

data class PlantProposalResponse(
    val ok: Boolean = true,
    val message: String,
    val plantId: Long,
    val approvalStatus: String,
)

/**
 * Đề xuất cây của tiệm được nhận diện qua `plants.code` (không cần thêm cột):
 * `prop_p{partnerId}_{slug}_{rand}` + `is_active = FALSE`. Duyệt = đổi sang mã thường và bật hiển thị;
 * từ chối = xóa (cây chờ duyệt không thể có chậu hay phiếu đổi vì mọi thao tác đó đòi `is_active = TRUE`).
 */
object PlantProposalCode {
    const val PREFIX = "prop_p"

    /** Mẫu LIKE cho mọi đề xuất (`_` phải escape vì là ký tự đại diện của LIKE). */
    const val LIKE_ANY = "prop\\_p%"

    fun likeForPartner(partnerId: Long) = "prop\\_p$partnerId\\_%"

    fun isProposal(code: String?) = code?.startsWith(PREFIX) == true

    fun partnerOf(code: String?): Long? =
        code?.takeIf { isProposal(it) }?.removePrefix(PREFIX)?.substringBefore('_')?.toLongOrNull()

    fun slug(name: String, maxLen: Int): String {
        val noAccent = java.text.Normalizer.normalize(name.replace('đ', 'd').replace('Đ', 'D'), java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{Mn}+"), "")
        return noAccent.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "plant" }.take(maxLen).trim('_')
    }

    private fun rand() = java.util.UUID.randomUUID().toString().replace("-", "").take(6)

    /** Khớp ràng buộc `^[a-zA-Z0-9_]{2,50}$` của mã cây. */
    fun forProposal(partnerId: Long, name: String) = "$PREFIX${partnerId}_${slug(name, 24)}_${rand()}"

    fun forApproved(name: String) = "${slug(name, 40)}_${rand()}"
}
