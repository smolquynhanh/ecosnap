package com.ecosnap.common

data class PageResponse<T>(
    val page: Int,
    val limit: Int,
    val total: Long,
    val data: List<T>,
)
