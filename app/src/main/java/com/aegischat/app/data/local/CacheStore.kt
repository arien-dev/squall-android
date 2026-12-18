package com.aegischat.app.data.local

import android.content.Context
import java.io.File

/** Holds decrypted media only in the app cache and wipes it on logout. */
class CacheStore(context: Context) {
    private val root = File(context.applicationContext.cacheDir, "squall_media")

    fun fileFor(name: String): File {
        root.mkdirs()
        val safe = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(root, safe)
    }

    fun write(name: String, bytes: ByteArray): File {
        val file = fileFor(name)
        file.writeBytes(bytes)
        return file
    }

    fun clear() {
        if (root.exists()) root.deleteRecursively()
    }
}
