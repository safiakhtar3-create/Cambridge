package com.example.viewer

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class CapturedPhoto(
    val id: Long,
    val fileName: String,
    val shareUri: Uri,
    val gallerySaved: Boolean,
    val thumbnail: Bitmap,
    val timestampMs: Long
)

object PhotoSaver {
    fun saveCapturedPhoto(context: Context, jpegBytes: ByteArray): CapturedPhoto {
        val now = System.currentTimeMillis()
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
        val fileName = "CamBridge_$stamp.jpg"

        // 1. Save a local copy in app files/captures for reliable in-app viewing and FileProvider sharing
        val capturesDir = File(context.filesDir, "captures").apply { mkdirs() }
        val localFile = File(capturesDir, fileName)
        FileOutputStream(localFile).use { it.write(jpegBytes) }
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            localFile
        )

        // 2. Also insert into system Gallery (Pictures/CamBridge) via MediaStore
        val gallerySaved = insertIntoMediaStore(context, fileName, jpegBytes)

        // 3. Decode EXIF-aware preview bitmap
        val previewBitmap = decodeOrientedBitmap(jpegBytes, maxEdgePx = 1440)

        return CapturedPhoto(
            id = now,
            fileName = fileName,
            shareUri = shareUri,
            gallerySaved = gallerySaved,
            thumbnail = previewBitmap,
            timestampMs = now
        )
    }

    private fun insertIntoMediaStore(
        context: Context,
        fileName: String,
        jpegBytes: ByteArray
    ): Boolean {
        return try {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Images.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_PICTURES}/CamBridge"
                    )
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }
            val itemUri = resolver.insert(collection, values) ?: return false
            resolver.openOutputStream(itemUri)?.use { out ->
                out.write(jpegBytes)
            } ?: return false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(itemUri, doneValues, null, null)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    fun decodeOrientedBitmap(jpegBytes: ByteArray, maxEdgePx: Int = 1280): Bitmap {
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, boundsOpts)
        var sampleSize = 1
        val maxOrig = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        while (maxOrig / sampleSize > maxEdgePx) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
        val decoded = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size, decodeOpts)
            ?: return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)

        val rotation = try {
            val exif = ExifInterface(ByteArrayInputStream(jpegBytes))
            when (exif.getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )) {
                ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                else -> 0f
            }
        } catch (_: Exception) {
            0f
        }

        return if (rotation != 0f) {
            val matrix = Matrix().apply { postRotate(rotation) }
            val rotated = Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            if (rotated !== decoded) decoded.recycle()
            rotated
        } else {
            decoded
        }
    }
}
