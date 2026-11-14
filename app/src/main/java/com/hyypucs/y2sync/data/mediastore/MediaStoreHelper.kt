package com.hyypucs.y2sync.data.mediastore

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import java.io.File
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
        timestampEpochMs: Long? = null,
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

            val ext = fileName.substringAfterLast('.', "").lowercase()
            val mimeType = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
                ?: if (isVideo) "video/mp4" else "image/jpeg"
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                if (timestampEpochMs != null && timestampEpochMs > 0L) {
                    put(MediaStore.MediaColumns.DATE_MODIFIED, timestampEpochMs / 1000)
                    put(MediaStore.MediaColumns.DATE_ADDED, timestampEpochMs / 1000)
                    if (!isVideo) {
                        put(MediaStore.Images.Media.DATE_TAKEN, timestampEpochMs)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        put(MediaStore.Video.Media.DATE_TAKEN, timestampEpochMs)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                } else {
                    // API 28 이하에는 RELATIVE_PATH가 없어 물리 경로(DATA)를 직접 지정해야 하위 폴더가 적용된다
                    val baseDir = if (isVideo) {
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                    } else {
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                    }
                    val targetDir = File(baseDir, subFolder).apply { if (!exists()) mkdirs() }
                    @Suppress("DEPRECATION")
                    put(MediaStore.MediaColumns.DATA, File(targetDir, fileName).absolutePath)
                }
            }

            resolver.insert(collectionUri, contentValues) ?: return Pair(null, 0L)
        }

        var totalCopied = 0L
        try {
            val mode = if (append) "wa" else "w"
            val outputStream: OutputStream? = resolver.openOutputStream(itemUri, mode)
            if (outputStream == null) {
                if (existingUri == null) {
                    try { resolver.delete(itemUri, null, null) } catch (_: Exception) {}
                }
                return Pair(null, 0L)
            }

            outputStream.use { out ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    out.write(buffer, 0, bytesRead)
                    totalCopied += bytesRead

                    // 취소/네트워크 단절 체크: 중단된 복사는 실패로 처리한다
                    if (onProgress != null && !onProgress(totalCopied)) {
                        out.flush()
                        if (existingUri == null) {
                            try { resolver.delete(itemUri, null, null) } catch (_: Exception) {}
                        }
                        return Pair(null, totalCopied)
                    }
                }
                out.flush()
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val updateValues = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                    if (timestampEpochMs != null && timestampEpochMs > 0L) {
                        put(MediaStore.MediaColumns.DATE_MODIFIED, timestampEpochMs / 1000)
                    }
                }
                resolver.update(itemUri, updateValues, null, null)
            }
            return Pair(itemUri, totalCopied)
        } catch (_: Exception) {
            // 쓰기 실패 시 부분 파일을 성공으로 반환하면 손상된 미디어가 완료 처리된다.
            // 새로 만든 항목은 행 자체를 지우고 실패(null)로 반환한다.
            if (existingUri == null) {
                try { resolver.delete(itemUri, null, null) } catch (_: Exception) {}
            }
            return Pair(null, totalCopied)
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

    /**
     * 해당 subFolder 경로(예: "y2sync/2024/trip")에 남아있는 미디어 파일이 있는지 확인하고,
     * 파일이 전혀 없고 빈 디렉터리라면 디렉터리를 정리(삭제)합니다.
     */
    fun cleanEmptySubFolderIfNoMedia(subFolder: String, isVideo: Boolean = false) {
        val normFolder = subFolder.trim().replace('\\', '/').trim('/')
        if (normFolder.isEmpty()) return

        val resolver = context.contentResolver
        val relativePathPrefix = if (isVideo) {
            "${Environment.DIRECTORY_MOVIES}/$normFolder"
        } else {
            "${Environment.DIRECTORY_PICTURES}/$normFolder"
        }
        val pathWithSlash = if (relativePathPrefix.endsWith('/')) relativePathPrefix else "$relativePathPrefix/"

        val collectionUri = if (isVideo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
        }

        val hasMedia = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val projection = arrayOf(MediaStore.MediaColumns._ID)
                val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ?"
                val selectionArgs = arrayOf("$pathWithSlash%")
                resolver.query(collectionUri, projection, selection, selectionArgs, null)?.use { cursor ->
                    cursor.moveToFirst()
                } ?: false
            } else {
                val projection = arrayOf(MediaStore.MediaColumns._ID)
                val selection = "${MediaStore.MediaColumns.DATA} LIKE ?"
                val baseDir = if (isVideo) {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                } else {
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
                }
                val dirFile = File(baseDir, normFolder)
                val selectionArgs = arrayOf("${dirFile.absolutePath}/%")
                resolver.query(collectionUri, projection, selection, selectionArgs, null)?.use { cursor ->
                    cursor.moveToFirst()
                } ?: false
            }
        } catch (_: Exception) {
            true // 오류 시 삭제 보류
        }

        if (!hasMedia) {
            val baseDir = if (isVideo) {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            } else {
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
            }
            cleanEmptyPhysicalDirectories(baseDir, normFolder)
        }
    }

    private fun cleanEmptyPhysicalDirectories(baseDir: File, relPath: String) {
        val segments = relPath.split('/').filter { it.isNotBlank() }
        if (segments.isEmpty()) return

        val dirChain = mutableListOf<File>()
        var cur = baseDir
        for (seg in segments) {
            cur = File(cur, seg)
            if (cur.exists() && cur.isDirectory) {
                dirChain.add(cur)
            } else {
                break
            }
        }

        for (i in dirChain.indices.reversed()) {
            val dir = dirChain[i]
            val files = dir.listFiles()
            if (files != null && files.isEmpty()) {
                try {
                    dir.delete()
                } catch (_: Exception) {
                }
            } else {
                break
            }
        }
    }

    data class ExistingMediaInfo(
        val uri: Uri,
        val size: Long
    )

    fun findExistingMedia(fileName: String, subFolder: String): ExistingMediaInfo? {
        val isVideo = isVideoFile(fileName)
        val resolver = context.contentResolver
        val collectionUri: Uri = if (isVideo) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
        }

        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DISPLAY_NAME
        )
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val selectionArgs = arrayOf(fileName)

        return try {
            resolver.query(collectionUri, projection, selection, selectionArgs, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val sizeIndex = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns.SIZE)
                    val id = cursor.getLong(idIndex)
                    val size = cursor.getLong(sizeIndex)
                    val itemUri = Uri.withAppendedPath(collectionUri, id.toString())
                    ExistingMediaInfo(itemUri, size)
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }
}
