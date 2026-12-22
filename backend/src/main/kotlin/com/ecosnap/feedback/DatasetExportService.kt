package com.ecosnap.feedback

import com.ecosnap.storage.StorageService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@Service
class DatasetExportService(
    private val feedbackRepository: FeedbackRepository,
    private val storageService: StorageService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun writeApprovedDatasetZip(
        outputStream: OutputStream,
        onlyUntrained: Boolean = true,
        limit: Int = 2000,
        afterId: Long = 0,
    ) {
        val safeLimit = limit.coerceIn(1, 10_000)
        val samples = feedbackRepository.findApprovedForExport(onlyUntrained, safeLimit, afterId)

        ZipOutputStream(outputStream).use { zip ->
            val manifest = StringBuilder()
            manifest.appendLine(
                "feedback_id,scan_id,zip_entry_path,predicted_code,suggested_code,verified_code,confidence,model_version,created_at"
            )

            for (sample in samples) {
                val bytes = storageService.readBytes(sample.imagePath)
                if (bytes == null) {
                    log.warn("Missing image file {} for scan {}, skipping in dataset export", sample.imagePath, sample.scanId)
                    continue
                }

                val baseFilename = sample.imagePath.substringAfterLast('/')
                val entryPath = "${sample.verifiedCode}/${sample.scanId}_$baseFilename"

                zip.putNextEntry(ZipEntry(entryPath))
                zip.write(bytes)
                zip.closeEntry()

                manifest.appendLine(
                    listOf(
                        sample.feedbackId.toString(),
                        sample.scanId.toString(),
                        csvEscape(entryPath),
                        csvEscape(sample.predictedCode),
                        csvEscape(sample.suggestedCode),
                        csvEscape(sample.verifiedCode),
                        sample.confidence.toString(),
                        csvEscape(sample.modelVersion.orEmpty()),
                        csvEscape(sample.createdAt.toString()),
                    ).joinToString(",")
                )
            }

            // Advance past missing files too, even when a whole batch has no readable images.
            zip.putNextEntry(ZipEntry("next_cursor.txt"))
            val next = if (samples.size == safeLimit) samples.last().feedbackId else 0L
            zip.write(next.toString().toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("manifest.csv"))
            zip.write(manifest.toString().toByteArray(StandardCharsets.UTF_8))
            zip.closeEntry()
        }
    }

    private fun csvEscape(value: String): String {
        val needsQuotes = value.contains(',') || value.contains('"') || value.contains('\n') || value.contains('\r')
        return if (needsQuotes) "\"${value.replace("\"", "\"\"")}\"" else value
    }
}
