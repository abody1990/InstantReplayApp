package com.instantreplay.camera

import java.io.File
import java.util.ArrayDeque

class RingBufferManager(
    private val cacheDir: File,
    private val maxChunks: Int = 6
) {
    private val completedChunks = ArrayDeque<File>()
    private var chunkIndex = 0

    fun createNextChunkFile(): File {
        chunkIndex++
        return File(cacheDir, "chunk_$chunkIndex.mp4")
    }

    @Synchronized
    fun onChunkCompleted(file: File) {
        completedChunks.addLast(file)
        if (completedChunks.size > maxChunks) {
            val oldest = completedChunks.removeFirst()
            if (oldest.exists()) oldest.delete()
        }
    }

    @Synchronized
    fun getReplayChunks(): List<File> {
        return completedChunks.toList()
    }

    @Synchronized
    fun createHighlightSnapshot(count: Int = 2): List<File> {
        val targetChunks = completedChunks.toList().takeLast(count)
        val timestamp = System.currentTimeMillis()
        return targetChunks.mapIndexedNotNull { index, sourceFile ->
            if (sourceFile.exists()) {
                val copyFile = File(cacheDir, "highlight_${timestamp}_$index.mp4")
                sourceFile.copyTo(copyFile, overwrite = true)
                copyFile
            } else {
                null
            }
        }
    }

    @Synchronized
    fun clearAll() {
        completedChunks.forEach { if (it.exists()) it.delete() }
        completedChunks.clear()
    }
}
