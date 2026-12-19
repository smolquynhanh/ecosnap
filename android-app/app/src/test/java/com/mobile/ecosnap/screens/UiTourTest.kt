package com.mobile.ecosnap.screens

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.test.core.app.ApplicationProvider
import com.mobile.ecosnap.EcoSnapApp
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier
import com.mobile.ecosnap.core.ui.BaseNavHostActivity
import com.mobile.ecosnap.ui.admin.AdminMainActivity
import com.mobile.ecosnap.ui.auth.LoginActivity
import com.mobile.ecosnap.ui.auth.RegisterActivity
import com.mobile.ecosnap.ui.auth.WelcomeActivity
import com.mobile.ecosnap.ui.partner.PartnerMainActivity
import com.mobile.ecosnap.ui.user.EditProfileActivity
import com.mobile.ecosnap.ui.user.LeaderboardActivity
import com.mobile.ecosnap.ui.user.LookupActivity
import com.mobile.ecosnap.ui.user.MyCodesActivity
import com.mobile.ecosnap.ui.user.PlantDetailActivity
import com.mobile.ecosnap.ui.user.ScanActivity
import com.mobile.ecosnap.ui.user.ScanResultActivity
import com.mobile.ecosnap.ui.user.SuggestPointActivity
import com.mobile.ecosnap.ui.user.UserMainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assume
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

/**
 * Test-only "UI tour": renders the main screens of every role to PNG so UI changes can be reviewed
 * side by side. Talks to a locally running backend (http://127.0.0.1:3000, profile dev) exactly like
 * the app does. Skipped unless ECOSNAP_UI_TOUR=1, so the normal unit-test run is unaffected.
 *
 *   ECOSNAP_UI_TOUR=1 ECOSNAP_SHOTS_DIR=/tmp/shots ./gradlew :app:testDebugUnitTest --tests '*UiTourTest*'
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@LooperMode(LooperMode.Mode.PAUSED)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = EcoSnapApp::class)
class UiTourTest {

    private val app get() = ApplicationProvider.getApplicationContext<EcoSnapApp>()
    private val outDir by lazy {
        File(System.getenv("ECOSNAP_SHOTS_DIR") ?: "build/ui-tour").apply { mkdirs() }
    }

    private fun settle(ms: Long = 2500) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(60))
            Thread.sleep(40)
        }
    }

    private fun save(activity: Activity, name: String) {
        val root = activity.window.decorView
        settle(300)
        val w = root.width.takeIf { it > 0 } ?: 1233
        val h = root.height.takeIf { it > 0 } ?: 2673
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        root.draw(c)
        FileOutputStream(File(outDir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        println("UI_TOUR saved $name")
    }

    private fun <T : Activity> shoot(
        name: String,
        cls: Class<T>,
        intent: Intent = Intent(app, cls),
        wait: Long = 3500,
        after: (T) -> Unit = {},
    ) {
        runCatching {
            val ctrl = Robolectric.buildActivity(cls, intent).setup()
            settle(wait)
            val act = ctrl.get()
            after(act)
            settle(800)
            save(act, name)
            runCatching { ctrl.pause().stop().destroy() }
        }.onFailure { println("UI_TOUR failed $name: $it"); it.printStackTrace() }
    }

    private fun <T : BaseNavHostActivity> tabs(prefix: String, cls: Class<T>, items: List<Pair<Int, String>>) {
        runCatching {
            val ctrl = Robolectric.buildActivity(cls, Intent(app, cls)).setup()
            settle(3500)
            val act = ctrl.get()
            items.forEach { (id, name) ->
                act.selectTab(id)
                settle(if (id == R.id.nav_map) 15000 else 3500) // map tiles load asynchronously over the network
                save(act, "$prefix-$name")
            }
            runCatching { ctrl.pause().stop().destroy() }
        }.onFailure { println("UI_TOUR failed $prefix: $it"); it.printStackTrace() }
    }

    private fun login(identifier: String, password: String) {
        val c = app.container
        c.sessionManager.clearSession()
        val res = runBlocking { c.ecoRepository.login(identifier, password) }
        println("UI_TOUR login $identifier -> $res")
    }

    private fun demoPhoto(): Uri {
        val bmp = Bitmap.createBitmap(900, 1200, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.rgb(226, 232, 228))
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.color = Color.rgb(200, 210, 204); c.drawRect(0f, 860f, 900f, 1200f, p)
        p.color = Color.argb(150, 120, 190, 220); c.drawRoundRect(RectF(330f, 330f, 570f, 980f), 70f, 70f, p)
        p.color = Color.rgb(40, 110, 170); c.drawRoundRect(RectF(390f, 220f, 510f, 340f), 18f, 18f, p)
        p.color = Color.rgb(60, 150, 90); c.drawRect(330f, 560f, 570f, 700f, p)
        val f = File(app.cacheDir, "tour_photo.jpg")
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        return Uri.fromFile(f)
    }

    @Test
    fun tour() {
        Assume.assumeTrue(System.getenv("ECOSNAP_UI_TOUR") == "1")

        app.container.sessionManager.clearSession()
        shoot("01-welcome", WelcomeActivity::class.java)
        shoot("02-login", LoginActivity::class.java)
        shoot("03-register", RegisterActivity::class.java)

        login("user@ecosnap.local", "EcoUser@2026")
        tabs("user", UserMainActivity::class.java, listOf(
            R.id.nav_home to "10-home",
            R.id.nav_history to "11-history",
            R.id.nav_plants to "12-plants",
            R.id.nav_map to "13-map",
            R.id.nav_profile to "14-profile",
        ))
        shoot("20-scan-camera", ScanActivity::class.java)
        shoot(
            "21-scan-result", ScanResultActivity::class.java,
            Intent(app, ScanResultActivity::class.java).setData(demoPhoto()), wait = 3000,
        ) { act ->
            val pred = OnDeviceWasteClassifier.PredictionResult(
                categoryCode = "plastic", confidence01 = 0.93, confidencePct = 93f,
                alternatives = listOf("metal" to 4f, "paper" to 2f),
                modelVersion = OnDeviceWasteClassifier.DEFAULT_MODEL_VERSION, inferenceMs = 84,
                jpegBytes = ByteArray(0),
            )
            ScanResultActivity::class.java.declaredMethods.first { it.name == "renderPrediction" }
                .apply { isAccessible = true }.invoke(act, pred)
            act.findViewById<View>(R.id.tvError)?.visibility = View.GONE
        }
        shoot(
            "21b-scan-result-textile", ScanResultActivity::class.java,
            Intent(app, ScanResultActivity::class.java).setData(demoPhoto()), wait = 3000,
        ) { act ->
            val pred = OnDeviceWasteClassifier.PredictionResult(
                categoryCode = "textile", confidence01 = 0.93, confidencePct = 93f, alternatives = emptyList(),
                modelVersion = OnDeviceWasteClassifier.DEFAULT_MODEL_VERSION, inferenceMs = 84,
                jpegBytes = ByteArray(0),
            )
            ScanResultActivity::class.java.declaredMethods.first { it.name == "renderPrediction" }
                .apply { isAccessible = true }.invoke(act, pred)
            act.findViewById<View>(R.id.tvError)?.visibility = View.GONE
            (act.findViewById<ViewGroup>(R.id.chipsTextile).getChildAt(2)).performClick()
        }
        shoot("22-leaderboard", LeaderboardActivity::class.java)
        shoot("23-plant-detail", PlantDetailActivity::class.java,
            Intent(app, PlantDetailActivity::class.java).putExtra(PlantDetailActivity.EXTRA_PLANT_ID, 1L))
        shoot("24-my-codes", MyCodesActivity::class.java)
        shoot("25-lookup", LookupActivity::class.java)
        shoot("26-suggest-point", SuggestPointActivity::class.java)
        shoot("27-edit-profile", EditProfileActivity::class.java)

        login("shop@ecosnap.local", "EcoShop@2026")
        tabs("partner", PartnerMainActivity::class.java, listOf(
            R.id.nav_stats to "30-stats",
            R.id.nav_stock to "31-stock",
            R.id.nav_history to "32-history",
            R.id.nav_staff to "33-staff",
            R.id.nav_scan to "34-scan",
        ))

        login("admin@ecosnap.local", "EcoAdmin@2026")
        tabs("admin", AdminMainActivity::class.java, listOf(
            R.id.nav_dashboard to "40-dashboard",
            R.id.nav_users to "41-users",
            R.id.nav_points to "42-points",
            R.id.nav_catalog to "43-catalog",
            R.id.nav_email to "44-email",
        ))
    }
}
