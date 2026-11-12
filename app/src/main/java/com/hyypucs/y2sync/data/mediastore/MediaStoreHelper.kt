package com.hyypucs.y2sync.data.mediastore

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaStoreHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val videoExtensions = setOf("mp4", "mkv", "mov", "avi", "webm")

    fun isVideoFile(fileName: String): Boolean {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return videoExtensions.contains(ext)
    }

    fun saveMediaStream(
        fileName: String,
        subFolder: String,
        inputStream: InputStream,
        append: Boolean = false,
        existingUri: Uri? = null,
        onProgress: ((bytesCopied: Long) -> Boolean)? = null
    ): Pair<Uri?, Long> {
        val isVideo = isVideoFile(fileName)
        val resolver = context.contentResolver

        val itemUri = if (existingUri != null) {
            existingUri
        } else {
            val collectionUri: Uri = if (isVideo) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                } else {
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI
                }
            }

            val relativePath = if (isVideo) {
                "${Environment.DIRECTORY_MOVIES}/$subFolder"
            } else {
                "${Environment.DIRECTORY_PICTURES}/$subFolder"
            }

            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(
                    MediaStore.MediaColumns.MIME_TYPE,
                    if (isVideo) "video/*" else "image/*"
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            resolver.insert(collectionUri, contentValues) ?: return Pair(null, 0L)
        }

        var totalCopied = 0L
        try {
            val mode = if (append) "wa" else "w"
            val outputStream: OutputStream? = resolver.openOutputStream(itemUri, mode)
            if (outputStream == null) {
                return Pair(null, 0L)
            }

            outputStream.use { out ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    out.write(buffer, 0, bytesRead)
                    totalCopied += bytesRead

                    // 취소/네트워크 단절 체크
                    if (onProgress != null && !onProgress(totalCopied)) {
                        out.flush()
                        return Pair(itemUri, totalCopied)
                    }
                }
                out.flush()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val updateValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, updateValues, null, null)
            }
            return Pair(itemUri, totalCopied)
        } catch (_: Exception) {
            return Pair(itemUri, totalCopied)
        }
    }

    fun deleteMediaUri(uri: Uri): Boolean {
        return try {
            val rows = context.contentResolver.delete(uri, null, null)
            rows > 0
        } catch (_: Exception) {
            false
        }
    }
}
