package com.mobile.ecosnap.ui.auth

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.RoleRouter
import com.mobile.ecosnap.databinding.ActivitySplashBinding
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ActivitySplashBinding.inflate(layoutInflater).root)

        lifecycleScope.launch {
            runCatching { appContainer.ecoRepository.getCategories() }
            delay(500L)
            routeNext()
        }
    }

    private suspend fun routeNext() {
        val sm = appContainer.sessionManager
        if (!sm.isLoggedIn()) {
            if (!sm.hasSeenWelcome()) {
                startActivity(Intent(this, WelcomeActivity::class.java))
                finish()
            } else {
                RoleRouter.navigateToLogin(this)
            }
            return
        }

        when (val res = appContainer.ecoRepository.refreshMe()) {
            is ApiResult.Success -> RoleRouter.openWorkspaceForUser(this, res.data)
            is ApiResult.Error -> {
                if (res.httpStatus == 401 || res.httpStatus == 403) {
                    sm.clearSession()
                    RoleRouter.navigateToLogin(this)
                } else {
                    RoleRouter.openWorkspaceForUser(this, sm.currentUser.value)
                }
            }
        }
    }
}
