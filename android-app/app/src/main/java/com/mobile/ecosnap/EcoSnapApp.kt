package com.mobile.ecosnap

import android.app.Application
import android.content.Context
import com.google.gson.Gson
import com.mobile.ecosnap.core.data.EcoSnapRepository
import com.mobile.ecosnap.core.network.NetworkClient
import com.mobile.ecosnap.core.session.SessionManager
import org.osmdroid.config.Configuration

class AppContainer(context: Context, testTransport: okhttp3.Interceptor? = null) {
    val gson: Gson = NetworkClient.createDefaultGson()
    val sessionManager: SessionManager = SessionManager(context, gson)
    val networkClient: NetworkClient = NetworkClient(sessionManager, gson, testTransport)
    val ecoRepository: EcoSnapRepository = EcoSnapRepository(networkClient, sessionManager)
}

open class EcoSnapApp : Application() {
    lateinit var container: AppContainer
        private set

    protected open fun createContainer() = AppContainer(this)

    override fun onCreate() {
        super.onCreate()
        Configuration.getInstance().userAgentValue = packageName
        container = createContainer()
    }
}

val Context.appContainer: AppContainer
    get() = (applicationContext as EcoSnapApp).container
