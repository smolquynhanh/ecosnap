package com.mobile.ecosnap.core.session

import android.content.Context
import android.content.SharedPreferences
import com.google.gson.Gson
import com.mobile.ecosnap.core.config.AppConfig
import com.mobile.ecosnap.core.model.UserSummary
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Quản lý tập trung phiên đăng nhập (JWT + UserSummary), trạng thái Welcome và địa chỉ máy chủ API.
 */
class SessionManager(
    context: Context,
    private val gson: Gson,
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(AppConfig.SESSION_PREFS_NAME, Context.MODE_PRIVATE)

    private val _currentUser = MutableStateFlow(loadStoredUser())
    val currentUser: StateFlow<UserSummary?> = _currentUser.asStateFlow()

    private val _sessionExpiredEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val sessionExpiredEvents: SharedFlow<Unit> = _sessionExpiredEvents.asSharedFlow()

    fun getAccessToken(): String? = prefs.getString(KEY_TOKEN, null)?.takeIf { it.isNotBlank() }

    fun isLoggedIn(): Boolean = getAccessToken() != null && _currentUser.value != null

    fun hasSeenWelcome(): Boolean = prefs.getBoolean(KEY_WELCOME_SEEN, false)

    fun markWelcomeSeen() {
        prefs.edit().putBoolean(KEY_WELCOME_SEEN, true).apply()
    }

    fun saveSession(token: String, user: UserSummary) {
        prefs.edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_USER_JSON, gson.toJson(user))
            .apply()
        _currentUser.value = user
    }

    fun updateUser(user: UserSummary) {
        prefs.edit()
            .putString(KEY_USER_JSON, gson.toJson(user))
            .apply()
        _currentUser.value = user
    }

    fun clearSession() {
        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USER_JSON)
            .apply()
        _currentUser.value = null
    }

    fun onUnauthorizedFromServer() {
        val hadToken = getAccessToken() != null
        clearSession()
        if (hadToken) {
            _sessionExpiredEvents.tryEmit(Unit)
        }
    }

    @Volatile
    private var detectedLocalOrigin: String = "http://127.0.0.1:3000"

    fun updateDetectedLocalOrigin(origin: String) {
        val clean = origin.trim().trimEnd('/')
        if (clean.isNotEmpty()) {
            detectedLocalOrigin = clean
        }
    }

    fun hasCustomApiBaseUrl(): Boolean =
        !prefs.getString(KEY_CUSTOM_BASE_URL, null).isNullOrBlank()

    fun getApiBaseUrl(): String {
        val custom = prefs.getString(KEY_CUSTOM_BASE_URL, null)
        return AppConfig.normalizeApiBaseUrl(custom)
    }

    fun getServerOrigin(): String =
        getApiBaseUrl().substringBefore("/api/v1").trimEnd('/')

    fun getDisplayServerLabel(): String =
        if (hasCustomApiBaseUrl() || !AppConfig.isDefaultBaseLocal()) {
            getServerOrigin().removePrefix("http://").removePrefix("https://")
        } else {
            "Local (127.0.0.1 / 10.0.2.2:3000)"
        }

    /**
     * Chuẩn hóa đường dẫn ảnh `/static/...` hoặc `http://localhost:3000/uploads/...`
     * sang đúng host máy chủ đang kết nối (Cloud HTTPS, IP LAN máy thật hoặc Local Emulator/USB).
     */
    fun resolveAssetUrl(url: String?): String? {
        if (url.isNullOrBlank()) return null
        val origin = if (hasCustomApiBaseUrl() || !AppConfig.isDefaultBaseLocal()) {
            getServerOrigin()
        } else {
            detectedLocalOrigin
        }
        if (url.startsWith("http://localhost:3000")) {
            return origin + url.removePrefix("http://localhost:3000")
        }
        if (url.startsWith("http://127.0.0.1:3000")) {
            return origin + url.removePrefix("http://127.0.0.1:3000")
        }
        if (url.startsWith("http://") || url.startsWith("https://")) return url
        return "$origin/${url.trimStart('/')}"
    }

    fun setApiBaseUrl(rawUrl: String?) {
        val cleaned = rawUrl?.trim().orEmpty()
        if (cleaned.isEmpty()) {
            prefs.edit().remove(KEY_CUSTOM_BASE_URL).apply()
        } else {
            prefs.edit().putString(KEY_CUSTOM_BASE_URL, AppConfig.normalizeApiBaseUrl(cleaned)).apply()
        }
    }

    private fun loadStoredUser(): UserSummary? {
        val json = prefs.getString(KEY_USER_JSON, null) ?: return null
        return runCatching { gson.fromJson(json, UserSummary::class.java) }.getOrNull()
    }

    companion object {
        private const val KEY_TOKEN = "jwt_token"
        private const val KEY_USER_JSON = "user_summary_json"
        private const val KEY_CUSTOM_BASE_URL = "custom_api_base_url"
        private const val KEY_WELCOME_SEEN = "welcome_seen"
    }
}
