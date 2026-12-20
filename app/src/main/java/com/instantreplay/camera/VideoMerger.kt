package com.instantreplay.camera

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import java.io.File
import java.io.FileInputStream

class VideoMerger(private val context: Context) {

    @OptIn(UnstableApi::class)
    fun mergeAndSaveToGallery(
        chunks: List<File>,
        onSuccess: (Uri?) -> Unit,
        onError: (String) -> Unit
    ) {
        if (chunks.isEmpty()) {
            onError("لا توجد مقاطع لدمجها")
            return
        }

        val editedItems = chunks.map { file ->
            EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file))).build()
        }
        val sequence = EditedMediaItemSequence(editedItems)
        val composition = Composition.Builder(listOf(sequence)).build()

        val tempMergedFile = File(context.cacheDir, "merged_${System.currentTimeMillis()}.mp4")

        val transformer = Transformer.Builder(context)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    val savedUri = copyFileToGallery(tempMergedFile)
                    tempMergedFile.delete()
                    onSuccess(savedUri)
                }

                override fun onError(
                    composition: Composition,
                    exportResult: ExportResult,
                    exportException: ExportException
                ) {
                    tempMergedFile.delete()
                    onError(exportException.localizedMessage ?: "حدث خطأ أثناء دمج الفيديو")
                }
            })
            .build()

        transformer.start(composition, tempMergedFile.absolutePath)
    }

    private fun copyFileToGallery(videoFile: File): Uri? {
        val fileName = "Replay_${System.currentTimeMillis()}.mp4"
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/InstantReplay")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, contentValues)

        uri?.let { targetUri ->
            resolver.openOutputStream(targetUri)?.use { outputStream ->
                FileInputStream(videoFile).use { inputStream ->
                    inputStream.copyTo(outputStream)
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                contentValues.clear()
                contentValues.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(targetUri, contentValues, null, null)
            }
        }
        return uri
    }
}
