package com.ecosnap.common

data class ErrorResponse(
    val error: ErrorDetail,
) {
    data class ErrorDetail(
        val code: String,
        val message: String,
    )

    companion object {
        fun of(code: String, message: String): ErrorResponse =
            ErrorResponse(ErrorDetail(code = code, message = message))
    }
}
