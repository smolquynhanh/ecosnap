package com.mobile.ecosnap.core.ui

import android.view.View
import androidx.annotation.DrawableRes
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.databinding.ViewStateBinding

class StateViewHelper(
    private val b: ViewStateBinding,
    private val content: View? = null,
) {
    fun loading(message: String = "Đang tải dữ liệu…") {
        b.stateRoot.visibility = View.VISIBLE
        content?.visibility = View.GONE
        b.stateProgress.visibility = View.VISIBLE
        b.stateIconWrap.visibility = View.GONE
        b.stateTitle.text = message
        b.stateMessage.visibility = View.GONE
        b.stateAction.visibility = View.GONE
    }

    fun empty(
        title: String,
        message: String,
        @DrawableRes icon: Int = R.drawable.ic_local_florist,
        action: String? = null,
        onAction: (() -> Unit)? = null,
    ) = render(title, message, icon, action, onAction, isError = false)

    fun error(message: String, onRetry: (() -> Unit)? = null) =
        render(
            title = "Ối, có chút trục trặc",
            message = message,
            icon = R.drawable.ic_error,
            action = if (onRetry != null) "Thử lại" else null,
            onAction = onRetry,
            isError = true,
        )

    private fun render(
        title: String,
        message: String,
        icon: Int,
        action: String?,
        onAction: (() -> Unit)?,
        isError: Boolean,
    ) {
        b.stateRoot.visibility = View.VISIBLE
        content?.visibility = View.GONE
        b.stateProgress.visibility = View.GONE
        b.stateIconWrap.visibility = View.VISIBLE
        b.stateIconWrap.setBackgroundResource(if (isError) R.drawable.bg_circle_error else R.drawable.bg_circle_tint)
        b.stateIcon.setImageResource(icon)
        val iconColor = if (isError) {
            b.root.context.getColor(R.color.eco_error)
        } else {
            b.root.context.themeColor(R.attr.ecoPrimary)
        }
        b.stateIcon.setColorFilter(iconColor)
        b.stateTitle.text = title
        b.stateMessage.visibility = View.VISIBLE
        b.stateMessage.text = message
        b.stateAction.visibility = if (action != null) View.VISIBLE else View.GONE
        b.stateAction.text = action
        b.stateAction.setOnClickListener { onAction?.invoke() }
    }

    fun hide() {
        b.stateRoot.visibility = View.GONE
        content?.visibility = View.VISIBLE
    }
}
