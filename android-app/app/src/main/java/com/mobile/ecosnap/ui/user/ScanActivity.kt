package com.mobile.ecosnap.ui.user

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivityScanBinding
import java.io.File

/**
 * Màn hình chụp ảnh rác bằng CameraX hoặc tải ảnh từ Thư viện -> chuyển sang [ScanResultActivity].
 */
class ScanActivity : BaseActivity<ActivityScanBinding>(
    bindingInflater = ActivityScanBinding::inflate,
    requireAuthentication = true,
) {
    private var imageCapture: ImageCapture? = null

    private val cameraPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) startCamera() else showNoPermission()
    }

    private val pickImage = registerForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { openResult(it) }
    }

    override fun setupViews(savedInstanceState: Bundle?) {
        binding.btnClose.setOnClickListener { finish() }
        binding.btnGallery.setDebouncedClickListener {
            pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        binding.btnShutter.setDebouncedClickListener { capture() }
        binding.btnGrant.setDebouncedClickListener {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startCamera()
        } else {
            cameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun showNoPermission() {
        binding.noPermission.visible(true)
        binding.frame.visible(false)
        binding.tvHint.visible(false)
    }

    private fun startCamera() {
        binding.noPermission.visible(false)
        binding.frame.visible(true)
        binding.tvHint.visible(true)
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(binding.preview.surfaceProvider)
                }
                imageCapture = ImageCapture.Builder()
                    .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                    .build()
                provider.unbindAll()
                provider.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            }.onFailure {
                toast("Không mở được camera. Bạn có thể chọn ảnh từ thư viện.")
                binding.tvHint.text = "Không có camera – hãy chọn ảnh từ Thư viện"
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun capture() {
        val ic = imageCapture ?: run {
            toast("Camera chưa sẵn sàng, bạn thử chọn ảnh từ thư viện nhé.")
            return
        }
        val dir = File(cacheDir, "captures").apply { mkdirs() }
        val file = File(dir, "scan_${System.currentTimeMillis()}.jpg")
        binding.progress.visible(true)
        binding.btnShutter.isEnabled = false
        ic.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                    binding.progress.visible(false)
                    binding.btnShutter.isEnabled = true
                    openResult(Uri.fromFile(file))
                }

                override fun onError(e: ImageCaptureException) {
                    binding.progress.visible(false)
                    binding.btnShutter.isEnabled = true
                    toast("Chụp ảnh chưa được, bạn thử lại nhé.")
                }
            },
        )
    }

    private fun openResult(uri: Uri) {
        startActivity(
            Intent(this, ScanResultActivity::class.java)
                .setData(uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        )
        finish()
    }
}
