package com.oaklauncher

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import java.io.File

object Posters {
    private fun target(video: File) = File(video.parentFile, video.name + ".poster.jpg")

    fun existing(video: File): File? = target(video).takeIf { it.length() > 0 }

    fun forget(video: File) {
        target(video).delete()
    }

    @Synchronized
    fun make(video: File): File? {
        existing(video)?.let { return it }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(video.absolutePath)
            val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
            val frame = (
                if (Build.VERSION.SDK_INT >= 27) retriever.getScaledFrameAtTime(0, option, 1920, 1080) else null
                ) ?: retriever.getFrameAtTime(0, option) ?: return null
            val temp = File(video.parentFile, video.name + ".poster.tmp")
            temp.outputStream().use { frame.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            frame.recycle()
            if (temp.renameTo(target(video))) target(video) else null
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}
