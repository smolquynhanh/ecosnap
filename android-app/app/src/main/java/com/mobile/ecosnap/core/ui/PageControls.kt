package com.mobile.ecosnap.core.ui

import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.model.PageResponse
import com.mobile.ecosnap.databinding.ViewPagerControlsBinding

fun ViewPagerControlsBinding.renderPage(data: PageResponse<*>, navigate: (Int) -> Unit) {
    val count = (data.total + data.limit - 1) / data.limit
    root.visible(count > 1)
    pageNumber.text = root.context.getString(R.string.number_of_pages, data.page, count)
    previous.isEnabled = data.page > 1
    next.isEnabled = data.page < count
    previous.setOnClickListener { navigate(data.page - 1) }
    next.setOnClickListener { navigate(data.page + 1) }
}
