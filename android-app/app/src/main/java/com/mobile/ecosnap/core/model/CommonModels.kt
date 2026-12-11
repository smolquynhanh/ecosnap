package com.mobile.ecosnap.core.model

/**
 * Khớp chuẩn ErrorResponse `{"error": {"code": "...", "message": "..."}}` của Backend Spring Boot.
 */
data class ErrorEnvelope(
    val error: ErrorDetail? = null,
) {
    data class ErrorDetail(
        val code: String? = null,
        val message: String? = null,
    )
}

/**
 * Khớp chuẩn phân trang `PageResponse<T>` từ Backend Spring Boot.
 */
data class PageResponse<T>(
    val page: Int,
    val limit: Int,
    val total: Long,
    val data: List<T> = emptyList(),
) {
    val items: List<T>
        get() = data
}

/**
 * Kết quả gọi API chuẩn hóa để mọi màn hình xử lý đồng nhất mà không cần lặp lại try/catch.
 */
sealed class ApiResult<out T> {
    data class Success<T>(val data: T) : ApiResult<T>()
    data class Error(
        val code: String,
        val message: String,
        val httpStatus: Int? = null,
    ) : ApiResult<Nothing>()

    inline fun onSuccess(action: (T) -> Unit): ApiResult<T> {
        if (this is Success) action(data)
        return this
    }

    inline fun onError(action: (Error) -> Unit): ApiResult<T> {
        if (this is Error) action(this)
        return this
    }
}

/**
 * Thông tin tài khoản người dùng đa vai trò (`user`, `partner` [`manager`/`staff`], `admin`) khớp `UserSummary` từ Backend.
 */
data class UserSummary(
    val id: Long,
    val username: String,
    val email: String,
    val fullName: String? = null,
    val phone: String? = null,
    val avatarUrl: String? = null,
    val role: String,
    val isConfirmed: Boolean = true,
    val isLocked: Boolean = false,
    val partnerId: Long? = null,
    val partnerName: String? = null,
    val partnerAddress: String? = null,
    val staffRole: String? = null,
    val adminLevel: String? = null,
    val totalPoints: Int? = null,
    val lifetimePoints: Int? = null,
    val pointsToday: Int? = null,
    val dailyPointsCap: Int? = null,
    val totalScans: Int? = null,
) {
    val displayName: String
        get() = fullName?.takeIf { it.isNotBlank() } ?: username

    val points: Int
        get() = totalPoints ?: 0

    val isCustomer: Boolean get() = role == "user"
    val isPartner: Boolean get() = role == "partner"
    val isPartnerManager: Boolean get() = role == "partner" && staffRole == "manager"
    val isAdmin: Boolean get() = role == "admin"

    val roleLabelVi: String
        get() = when (role) {
            "user" -> "Người dùng"
            "partner" -> if (staffRole == "manager") "Quản lý tiệm" else "Nhân viên tiệm"
            "admin" -> "Quản trị"
            else -> role
        }
}
