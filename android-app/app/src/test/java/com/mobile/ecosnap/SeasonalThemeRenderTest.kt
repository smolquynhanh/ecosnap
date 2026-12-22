package com.mobile.ecosnap

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.mobile.ecosnap.core.model.UserSummary
import com.mobile.ecosnap.core.theme.AppThemeMode
import com.mobile.ecosnap.core.theme.SeasonalThemeManager
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.ui.auth.SplashActivity
import com.mobile.ecosnap.ui.user.UserMainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = OfflineThemeApp::class)
class SeasonalThemeRenderTest {

    private val app get() = ApplicationProvider.getApplicationContext<EcoSnapApp>()

    @Before
    fun seedFakeSession() {
        app.container.sessionManager.saveSession(
            token = "fake-preview-token",
            user = UserSummary(
                id = 1L,
                username = "thao",
                email = "thao@ecosnap.local",
                fullName = "Minh Thảo",
                role = "user",
                totalPoints = 420,
                lifetimePoints = 680,
                pointsToday = 35,
                dailyPointsCap = 100,
                totalScans = 28,
            ),
        )
    }

    private fun savePreviewIfRequested(activity: Activity, name: String) {
        if (System.getenv("ECOSNAP_THEME_PREVIEW") != "1") return
        val dir = File(System.getenv("ECOSNAP_PREVIEW_DIR") ?: "build/theme-preview").apply { mkdirs() }
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250))
        val root = activity.window.decorView
        val w = root.width.takeIf { it > 0 } ?: 1233
        val h = root.height.takeIf { it > 0 } ?: 2673
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        root.draw(c)
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun christmasTheme_appliesFestiveColorsAndMulticolorBottomNav() {
        SeasonalThemeManager.setMode(app, AppThemeMode.CHRISTMAS)

        val splashCtrl = Robolectric.buildActivity(SplashActivity::class.java, Intent(app, SplashActivity::class.java)).setup()
        val splash = splashCtrl.get()
        assertEquals(app.getColor(R.color.xmas_primary), splash.themeColor(R.attr.ecoPrimary))
        savePreviewIfRequested(splash, "xmas-01-splash")
        splashCtrl.pause().stop().destroy()

        val ctrl = Robolectric.buildActivity(UserMainActivity::class.java, Intent(app, UserMainActivity::class.java)).setup()
        val act = ctrl.get()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))

        assertEquals(app.getColor(R.color.xmas_primary), act.themeColor(R.attr.ecoPrimary))
        assertEquals(app.getColor(R.color.xmas_bg), act.themeColor(R.attr.ecoBg))
        val nav = act.findViewById<BottomNavigationView>(R.id.bottomNav)
        assertNull("Christmas mode disables monochrome icon tint so multi-color icons render", nav.itemIconTintList)

        savePreviewIfRequested(act, "xmas-02-home")

        act.selectTab(R.id.nav_map)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        savePreviewIfRequested(act, "xmas-03-map-tab")

        act.selectTab(R.id.nav_profile)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        savePreviewIfRequested(act, "xmas-04-profile")

        ctrl.pause().stop().destroy()
    }

    @Test
    fun defaultTheme_preservesOriginalOliveColorsAndMonochromeBottomNav() {
        SeasonalThemeManager.setMode(app, AppThemeMode.DEFAULT)

        val ctrl = Robolectric.buildActivity(UserMainActivity::class.java, Intent(app, UserMainActivity::class.java)).setup()
        val act = ctrl.get()
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))

        assertEquals(app.getColor(R.color.eco_primary), act.themeColor(R.attr.ecoPrimary))
        assertEquals(app.getColor(R.color.eco_bg), act.themeColor(R.attr.ecoBg))
        val nav = act.findViewById<BottomNavigationView>(R.id.bottomNav)
        assertNotNull("Default mode keeps monochrome bottom nav tint", nav.itemIconTintList)

        savePreviewIfRequested(act, "default-01-home")

        act.selectTab(R.id.nav_profile)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        savePreviewIfRequested(act, "default-02-profile")

        ctrl.pause().stop().destroy()
    }
}

class OfflineThemeApp : EcoSnapApp() {
    override fun createContainer() = AppContainer(this) {
        throw java.io.IOException("Offline rendering test")
    }
}
