package com.ecosnap.storage

import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.mock.web.MockMultipartFile
import java.nio.file.Path

class LocalStorageServiceTest {

    @TempDir
    lateinit var tempDir: Path

    private fun service(maxMb: Int = 5): LocalStorageService = LocalStorageService(
        AppProperties(
            publicBaseUrl = "http://localhost:3000/",
            uploadDir = tempDir.toString(),
            scan = AppProperties.ScanProperties(maxImageMb = maxMb),
        )
    )

    @Test
    fun `saveScanImage stores valid jpeg and builds public url`() {
        val storage = service()
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val file = MockMultipartFile("image", "bottle.jpg", "image/jpeg", jpegBytes)

        val key = storage.saveScanImage(file)
        assertTrue(key.startsWith("scans/") && key.endsWith(".jpg"))
        assertArrayEquals(jpegBytes, storage.readBytes(key))
        assertEquals("http://localhost:3000/uploads/$key", storage.urlFor(key))

        storage.deleteIfExists(key)
        assertNull(storage.readBytes(key))
    }

    @Test
    fun `saveScanImage rejects spoofed magic bytes and oversized file`() {
        val storage = service(maxMb = 1)

        val fakeJpeg = MockMultipartFile("image", "evil.jpg", "image/jpeg", "not-an-image".toByteArray())
        val mimeErr = assertThrows(ApiException::class.java) { storage.saveScanImage(fakeJpeg) }
        assertEquals("INVALID_FILE_TYPE", mimeErr.code)

        val tooBig = ByteArray(1024 * 1024 + 10) { 0xFF.toByte() }
        val bigFile = MockMultipartFile("image", "big.jpg", "image/jpeg", tooBig)
        val sizeErr = assertThrows(ApiException::class.java) { storage.saveScanImage(bigFile) }
        assertEquals("UPLOAD_ERROR", sizeErr.code)
    }

    @Test
    fun `saveModelFile stores tflite and computes sha256`() {
        val storage = service()
        val model = MockMultipartFile("file", "waste_v1.tflite", "application/octet-stream", byteArrayOf(1, 2, 3, 4))

        val saved = storage.saveModelFile(model, "mobilenetv3_v1.0.0")
        assertEquals("models/mobilenetv3_v1.0.0.tflite", saved.relativeKey)
        assertEquals(64, saved.sha256.length)
    }
}
