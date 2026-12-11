package com.mobile.ecosnap.core.network

import com.google.gson.FieldNamingPolicy
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.mobile.ecosnap.BuildConfig
import com.mobile.ecosnap.core.config.AppConfig
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.model.ErrorEnvelope
import com.mobile.ecosnap.core.session.SessionManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.logging.HttpLoggingInterceptor
import retrofit2.HttpException
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import java.io.IOException
import java.net.ConnectException
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Hạ tầng kết nối mạng dùng chung toàn ứng dụng:
 * - Gson cấu hình sẵn `LOWER_CASE_WITH_UNDERSCORES` khớp hoàn toàn với Jackson `SNAKE_CASE` ở Backend.
 * - Tự động ưu tiên cổng `127.0.0.1:3000` (qua `adb reverse`) và dự phòng sang `10.0.2.2:3000` khi ở chế độ mặc định,
 *   khắc phục triệt để lỗi treo kết nối trên Android Emulator thế hệ mới (`AndroidWifi 10.0.2.16`).
 * - Bỏ qua HTTP Proxy hệ thống đối với các địa chỉ nội bộ (`127.0.0.1`, `10.0.2.2`, `192.168.*`).
 * - `AuthInterceptor`: tự động đính kèm `Bearer <JWT>` và phát hiện phiên bị thu hồi (`401`).
 */
class NetworkClient(
    private val sessionManager: SessionManager,
    val gson: Gson = createDefaultGson(),
) {
    private val localBypassProxySelector = object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> {
            val host = uri?.host?.lowercase().orEmpty()
            val isLocal = host == "localhost" ||
                host == "127.0.0.1" ||
                host == "10.0.2.2" ||
                host.startsWith("192.168.") ||
                host.startsWith("10.")
            return if (isLocal) {
                listOf(Proxy.NO_PROXY)
            } else {
                getDefault()?.select(uri) ?: listOf(Proxy.NO_PROXY)
            }
        }

        override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: IOException?) = Unit
    }

    private val dynamicBaseUrlInterceptor = Interceptor { chain ->
        val original = chain.request()
        val defaultBase = AppConfig.DEFAULT_BASE_URL.toHttpUrlOrNull()

        if (defaultBase == null || original.url.host != defaultBase.host) {
            return@Interceptor chain.proceed(original)
        }

        // Nếu người dùng đã chỉ định rõ địa chỉ máy chủ (VD: IP Wi-Fi LAN hoặc ngrok), dùng đúng địa chỉ đó
        if (sessionManager.hasCustomApiBaseUrl()) {
            val customBase = sessionManager.getApiBaseUrl().toHttpUrlOrNull()
            val targetReq = if (customBase != null) rewriteBaseUrl(original, defaultBase, customBase) else original
            return@Interceptor chain.proceed(targetReq)
        }

        // Chế độ tự động mặc định cho Local Dev: chỉ thử nhanh `127.0.0.1:3000` (adb reverse) khi DEFAULT_BASE_URL là địa chỉ cục bộ.
        // Nếu APK được đóng gói trỏ thẳng lên Cloud HTTPS (VD: Render), đi thẳng tới Cloud không qua loopback.
        if (AppConfig.isDefaultBaseLocal()) {
            val loopbackBase = AppConfig.ADB_LOOPBACK_BASE_URL.toHttpUrlOrNull()
            val canReplayBody = original.body?.isOneShot() != true
            if (loopbackBase != null && canReplayBody) {
                try {
                    val loopbackReq = rewriteBaseUrl(original, defaultBase, loopbackBase)
                    val response = chain.withConnectTimeout(2, TimeUnit.SECONDS).proceed(loopbackReq)
                    sessionManager.updateDetectedLocalOrigin("http://127.0.0.1:3000")
                    return@Interceptor response
                } catch (_: IOException) {
                    // Tự động dự phòng sang 10.0.2.2:3000 bên dưới và đồng bộ host tải ảnh cho Glide
                    sessionManager.updateDetectedLocalOrigin("${defaultBase.scheme}://${defaultBase.host}:${defaultBase.port}")
                }
            }
        }

        chain.proceed(original)
    }

    private val authInterceptor = Interceptor { chain ->
        val original = chain.request()
        val path = original.url.encodedPath
        val isPublicAuthCall = path.endsWith("/auth/login") || path.endsWith("/auth/register")

        val requestBuilder = original.newBuilder()
            .header("Accept", "application/json")

        val token = sessionManager.getAccessToken()
        if (!token.isNullOrBlank() && !isPublicAuthCall) {
            requestBuilder.header("Authorization", "Bearer $token")
        }

        val response = chain.proceed(requestBuilder.build())
        if (response.code == 401 && !isPublicAuthCall) {
            sessionManager.onUnauthorizedFromServer()
        }
        response
    }

    private val okHttpClient: OkHttpClient by lazy {
        val logging = HttpLoggingInterceptor().apply {
            level = if (BuildConfig.DEBUG) {
                HttpLoggingInterceptor.Level.BODY
            } else {
                HttpLoggingInterceptor.Level.NONE
            }
            redactHeader("Authorization")
        }

        OkHttpClient.Builder()
            .proxySelector(localBypassProxySelector)
            .connectTimeout(AppConfig.CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(AppConfig.READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .writeTimeout(AppConfig.WRITE_TIMEOUT_SEC, TimeUnit.SECONDS)
            .addInterceptor(dynamicBaseUrlInterceptor)
            .addInterceptor(authInterceptor)
            .addInterceptor(logging)
            .build()
    }

    private val retrofit: Retrofit by lazy {
        Retrofit.Builder()
            .baseUrl(AppConfig.DEFAULT_BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create(gson))
            .build()
    }

    fun <T> createService(serviceClass: Class<T>): T = retrofit.create(serviceClass)

    suspend fun <T> safeApiCall(block: suspend () -> T): ApiResult<T> =
        withContext(Dispatchers.IO) {
            try {
                val result = block()
                if (result is Response<*> && !result.isSuccessful) {
                    parseErrorBody(result.code(), result.errorBody()?.string())
                } else {
                    ApiResult.Success(result)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (ex: HttpException) {
                val rawBody = runCatching { ex.response()?.errorBody()?.string() }.getOrNull()
                parseErrorBody(ex.code(), rawBody)
            } catch (_: SocketTimeoutException) {
                ApiResult.Error(
                    code = "NETWORK_TIMEOUT",
                    message = "Máy chủ phản hồi quá thời gian chờ (${sessionManager.getApiBaseUrl()}). " +
                        "Nếu dùng máy thật hoặc Emulator bị chặn mạng nội bộ, hãy bấm biểu tượng bánh răng góc phải trên để chọn địa chỉ máy chủ.",
                )
            } catch (_: ConnectException) {
                ApiResult.Error(
                    code = "CONNECTION_REFUSED",
                    message = "Không kết nối được máy chủ tại ${sessionManager.getApiBaseUrl()}. Hãy kiểm tra Backend đã chạy cổng 3000 chưa.",
                )
            } catch (_: UnknownHostException) {
                ApiResult.Error(
                    code = "UNKNOWN_HOST",
                    message = "Không tìm thấy địa chỉ máy chủ (${sessionManager.getApiBaseUrl()}). Vui lòng kiểm tra Wi-Fi hoặc cấu hình Server URL.",
                )
            } catch (_: IOException) {
                ApiResult.Error(
                    code = "NETWORK_ERROR",
                    message = "Lỗi kết nối mạng. Vui lòng kiểm tra kết nối tới Backend (${sessionManager.getApiBaseUrl()}).",
                )
            } catch (ex: Exception) {
                ApiResult.Error(
                    code = "UNEXPECTED_ERROR",
                    message = ex.localizedMessage ?: "Đã xảy ra lỗi không xác định",
                )
            }
        }

    private fun rewriteBaseUrl(original: Request, defaultBase: HttpUrl, targetBase: HttpUrl): Request {
        val relativeSegments = original.url.encodedPath.removePrefix(defaultBase.encodedPath.trimEnd('/'))
        val newUrl = targetBase.newBuilder()
            .apply {
                relativeSegments.trimStart('/').split('/')
                    .filter { it.isNotEmpty() }
                    .forEach { addEncodedPathSegment(it) }
            }
            .encodedQuery(original.url.encodedQuery)
            .build()
        return original.newBuilder().url(newUrl).build()
    }

    private fun parseErrorBody(httpStatus: Int, rawBody: String?): ApiResult.Error {
        val parsed = rawBody?.takeIf { it.isNotBlank() }?.let {
            runCatching { gson.fromJson(it, ErrorEnvelope::class.java) }.getOrNull()
        }
        val code = parsed?.error?.code?.takeIf { it.isNotBlank() } ?: "HTTP_$httpStatus"
        val message = parsed?.error?.message?.takeIf { it.isNotBlank() } ?: defaultHttpMessage(httpStatus)
        return ApiResult.Error(code = code, message = message, httpStatus = httpStatus)
    }

    private fun defaultHttpMessage(status: Int): String = when (status) {
        400 -> "Dữ liệu gửi lên không hợp lệ"
        401 -> "Phiên đăng nhập không hợp lệ hoặc đã hết hạn"
        403 -> "Bạn không có quyền thực hiện thao tác này"
        404 -> "Không tìm thấy dữ liệu yêu cầu"
        409 -> "Dữ liệu bị trùng hoặc xung đột trạng thái"
        429 -> "Bạn thao tác quá nhanh, vui lòng thử lại sau"
        in 500..599 -> "Lỗi máy chủ ($status), vui lòng thử lại sau"
        else -> "Yêu cầu thất bại (mã $status)"
    }

    companion object {
        fun createDefaultGson(): Gson =
            GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .create()
    }
}
