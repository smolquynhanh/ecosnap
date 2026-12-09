package com.ecosnap.storage

import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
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
    fun `prepare and saveScanImage stores valid jpeg, computes sha256 and builds public url`() {
        val storage = service()
        val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3)
        val file = MockMultipartFile("image", "bottle.jpg", "image/jpeg", jpegBytes)

        val prepared = storage.prepareScanImage(file)
        assertEquals(64, prepared.sha256.length)

        val key = storage.savePreparedScanImage(prepared)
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
    fun `saveModelFile stores unique tflite files without overwriting existing version`() {
        val storage = service()
        val modelA = MockMultipartFile("file", "waste_v1.tflite", "application/octet-stream", byteArrayOf(1, 2, 3, 4))
        val modelB = MockMultipartFile("file", "waste_v1_dup.tflite", "application/octet-stream", byteArrayOf(5, 6, 7, 8))

        val savedA = storage.saveModelFile(modelA, "mobilenetv3_v1.0.0")
        val savedB = storage.saveModelFile(modelB, "mobilenetv3_v1.0.0")

        assertTrue(savedA.relativeKey.startsWith("models/mobilenetv3_v1.0.0_") && savedA.relativeKey.endsWith(".tflite"))
        assertNotEquals(savedA.relativeKey, savedB.relativeKey)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), storage.readBytes(savedA.relativeKey))
        assertArrayEquals(byteArrayOf(5, 6, 7, 8), storage.readBytes(savedB.relativeKey))
        assertEquals(64, savedA.sha256.length)
    }
}
