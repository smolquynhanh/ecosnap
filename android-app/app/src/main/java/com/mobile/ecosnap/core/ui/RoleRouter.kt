package com.mobile.ecosnap.core.ui

import android.app.Activity
import android.content.Intent
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.model.UserSummary
import com.mobile.ecosnap.ui.admin.AdminMainActivity
import com.mobile.ecosnap.ui.auth.LoginActivity
import com.mobile.ecosnap.ui.partner.PartnerMainActivity
import com.mobile.ecosnap.ui.user.UserMainActivity

/**
 * Bộ điều hướng theo vai trò dùng chung sau khi đăng nhập hoặc mở lại ứng dụng.
 */
object RoleRouter {
    fun openWorkspaceForUser(activity: Activity, user: UserSummary?) {
        val targetClass = when (user?.role) {
            "user" -> UserMainActivity::class.java
            "partner" -> PartnerMainActivity::class.java
            "admin" -> AdminMainActivity::class.java
            else -> LoginActivity::class.java
        }
        val intent = Intent(activity, targetClass).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        activity.startActivity(intent)
        activity.finish()
    }

    fun navigateToLogin(activity: Activity, expiredMessage: Boolean = false) {
        val intent = Intent(activity, LoginActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            if (expiredMessage) {
                putExtra(LoginActivity.EXTRA_SESSION_EXPIRED, true)
            }
        }
        activity.startActivity(intent)
        activity.finish()
    }
}

fun Activity.performLogout() {
    appContainer.sessionManager.clearSession()
    RoleRouter.navigateToLogin(this, expiredMessage = false)
}
