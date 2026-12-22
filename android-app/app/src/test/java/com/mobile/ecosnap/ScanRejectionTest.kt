package com.mobile.ecosnap

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.test.core.app.ApplicationProvider
import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier
import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier.PredictionResult
import com.mobile.ecosnap.core.model.UserSummary
import com.mobile.ecosnap.ui.user.ScanActivity
import com.mobile.ecosnap.ui.user.ScanResultActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.FileOutputStream
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w411dp-h891dp-xxhdpi", application = OfflineThemeApp::class)
class ScanRejectionTest {

    private val app get() = ApplicationProvider.getApplicationContext<EcoSnapApp>()

    private fun prediction(code: String, confidence: Double) = PredictionResult(
        categoryCode = code, confidence01 = confidence, confidencePct = (confidence * 100).toFloat(),
        alternatives = listOf("paper" to 28f), modelVersion = "test", inferenceMs = 1, jpegBytes = byteArrayOf(),
    )

    private fun withResult(pred: PredictionResult, check: (ScanResultActivity) -> Unit) {
        app.container.sessionManager.saveSession(
            token = "fake",
            user = UserSummary(
                id = 1L, username = "test", email = "test@ecosnap.local", fullName = "Test", role = "user",
                totalPoints = 0, lifetimePoints = 0, pointsToday = 0, dailyPointsCap = 100, totalScans = 0,
            ),
        )
        val ctrl = Robolectric.buildActivity(ScanResultActivity::class.java, Intent(app, ScanResultActivity::class.java)).setup()
        val act = ctrl.get()
        Thread.sleep(200)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        act.view<View>(R.id.tvError).visibility = View.GONE
        ScanResultActivity::class.java.getDeclaredMethod("renderPrediction", PredictionResult::class.java)
            .apply { isAccessible = true }.invoke(act, pred)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(200))
        check(act)
        ctrl.pause().stop().destroy()
    }

    private fun <T : View> ScanResultActivity.view(id: Int): T = findViewById(id)
    private fun ScanResultActivity.shown(id: Int) = view<View>(id).visibility == View.VISIBLE

    private fun ScanResultActivity.savePreviewIfRequested(name: String) {
        val dir = System.getenv("ECOSNAP_PREVIEW_DIR") ?: return
        val root = window.decorView
        val bmp = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(bmp))
        FileOutputStream(File(dir, "$name.png")).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `centerSquare keeps the middle and drops letterbox bars`() {
        val photo = Bitmap.createBitmap(96, 128, Bitmap.Config.ARGB_8888)
        photo.eraseColor(Color.BLACK)
        for (y in 16 until 112) for (x in 0 until 96) photo.setPixel(x, y, Color.WHITE)

        val square = OnDeviceWasteClassifier.centerSquare(photo)
        assertEquals(96 to 96, square.width to square.height)
        assertEquals(Color.WHITE, square.getPixel(0, 0))
        assertEquals(Color.WHITE, square.getPixel(95, 95))

        val wide = OnDeviceWasteClassifier.centerSquare(Bitmap.createBitmap(101, 50, Bitmap.Config.ARGB_8888))
        assertEquals(50 to 50, wide.width to wide.height)
    }

    @Test
    fun `below 55 percent hides the guess and only saves a manual choice without points`() {
        for (code in listOf("plastic", "textile")) withResult(prediction(code, 0.39)) { act ->
            assertTrue(act.shown(R.id.cardUnrecognized))
            assertFalse(act.shown(R.id.cardPrediction))
            assertFalse(act.shown(R.id.textile))
            assertFalse(act.shown(R.id.cardGuidance))
            val save = act.view<Button>(R.id.btnPrimary)
            assertFalse(save.isEnabled)
            act.savePreviewIfRequested("reject-$code-1")

            act.view<ViewGroup>(R.id.chipsClass).getChildAt(2).performClick()
            assertTrue(save.isEnabled)
            assertTrue(act.shown(R.id.cardGuidance))
            assertFalse(act.shown(R.id.cardPrediction))
            assertEquals("Lưu vào lịch sử (+0 điểm)", save.text.toString())
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(300))
            act.savePreviewIfRequested("reject-$code-2")
        }
    }

    @Test
    fun `not_waste shows a dialog and OK goes back to the camera`() {
        withResult(prediction("not_waste", 0.97)) { act ->
            assertFalse(act.shown(R.id.btnPrimary))
            assertFalse(act.shown(R.id.result))
            assertFalse(act.shown(R.id.analyzing))

            val dialog = ShadowDialog.getLatestDialog() as AlertDialog
            assertTrue(dialog.isShowing)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(ScanActivity::class.java.name, shadowOf(act).nextStartedActivity.component?.className)
            assertTrue(act.isFinishing)
        }
    }

    @Test
    fun `at 55 percent and above the prediction is still shown`() {
        withResult(prediction("plastic", 0.55)) { act ->
            assertFalse(act.shown(R.id.cardUnrecognized))
            assertTrue(act.shown(R.id.cardPrediction))
            assertTrue(act.view<Button>(R.id.btnPrimary).isEnabled)
            assertTrue(act.view<TextView>(R.id.tvClass).text.isNotBlank())
        }
    }

    @Test
    fun `manual choice only counts as certain when the model recognised waste`() {
        val rejected = prediction("plastic", 0.39)
        assertEquals(0.39, rejected.confidenceToSave("metal"), 0.0)
        assertEquals(0.39, rejected.confidenceToSave("plastic"), 0.0)

        val accepted = prediction("plastic", 0.7)
        assertEquals(1.0, accepted.confidenceToSave("metal"), 0.0)
        assertEquals(0.7, accepted.confidenceToSave("plastic"), 0.0)
    }
}
