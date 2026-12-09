package com.mobile.ecosnap

import android.app.Application
import android.content.Context
import com.google.gson.Gson
import com.mobile.ecosnap.core.data.EcoSnapRepository
import com.mobile.ecosnap.core.network.NetworkClient
import com.mobile.ecosnap.core.session.SessionManager
import org.osmdroid.config.Configuration

/**
 * Container quản lý tập trung các dependency dùng chung toàn ứng dụng (Singleton).
 */
class AppContainer(context: Context) {
    val gson: Gson = NetworkClient.createDefaultGson()
    val sessionManager: SessionManager = SessionManager(context, gson)
    val networkClient: NetworkClient = NetworkClient(sessionManager, gson)
    val ecoRepository: EcoSnapRepository = EcoSnapRepository(networkClient, sessionManager)
}

class EcoSnapApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        container = AppContainer(this)
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as EcoSnapApp).container
