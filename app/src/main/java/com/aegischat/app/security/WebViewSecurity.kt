package com.aegischat.app.security

import android.content.Context
import android.os.Build
import android.webkit.CookieManager
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import java.io.File

/**
 * Central WebView hardening. No privileged JavaScript bridges are registered anywhere in the app.
 * The server's CSP is respected as delivered; no external scripts/CDNs are injected.
 */
object WebViewSecurity {
    private const val LEGACY_MARKER = "passkey"

    /** WebView remote debugging is enabled only for debuggable builds. */
    fun configureDebugging(debuggable: Boolean) {
        WebView.setWebContentsDebuggingEnabled(debuggable)
    }

    @Suppress("DEPRECATION")
    fun harden(webView: WebView) {
        val settings = webView.settings
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.allowFileAccessFromFileURLs = false
        settings.allowUniversalAccessFromFileURLs = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            settings.safeBrowsingEnabled = true
        }
        settings.setGeolocationEnabled(false)
        settings.databaseEnabled = false
        settings.mediaPlaybackRequiresUserGesture = true
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = false
        settings.cacheMode = WebSettings.LOAD_NO_CACHE
        webView.isVerticalScrollBarEnabled = true
        webView.removeJavascriptInterface("Android")
        webView.removeJavascriptInterface("AndroidBridge")
        webView.removeJavascriptInterface("SquallBridge")
    }

    /** Clears all WebView storage (cookies, local storage, databases, caches) on logout/revocation. */
    fun clearStorage(context: Context) {
        runCatching {
            WebStorage.getInstance().deleteAllData()
        }
        runCatching {
            val cookies = CookieManager.getInstance()
            cookies.removeAllCookies(null)
            cookies.flush()
        }
        runCatching {
            context.deleteDatabase("webview.db")
            context.deleteDatabase("webviewCache.db")
        }
        runCatching {
            val dataDir = File(context.filesDir.parentFile, "app_webview")
            if (dataDir.exists()) dataDir.deleteRecursively()
            File(context.cacheDir, "WebView").deleteRecursively()
        }
    }

    /** Removes stored legacy passkey/credential keys and files from earlier client versions. */
    fun clearLegacyPasskeyData(context: Context) {
        val candidates = mutableListOf<File>()
        runCatching {
            File(context.applicationInfo.dataDir, "shared_prefs").listFiles()?.forEach { file ->
                if (file.name.contains(LEGACY_MARKER, ignoreCase = true) ||
                    file.name.contains("credential", ignoreCase = true) ||
                    file.name.contains("webauthn", ignoreCase = true)
                ) {
                    candidates += file
                } else {
                    runCatching {
                        val prefs = context.getSharedPreferences(file.nameWithoutExtension, Context.MODE_PRIVATE)
                        val editor = prefs.edit()
                        prefs.all.keys.filter { key ->
                            key.contains(LEGACY_MARKER, ignoreCase = true) ||
                                key.contains("webauthn", ignoreCase = true) ||
                                key.contains("credential_id", ignoreCase = true)
                        }.forEach { key -> editor.remove(key) }
                        editor.apply()
                    }
                }
            }
            File(context.applicationInfo.dataDir, "files").walkTopDown().forEach { file ->
                if (file.isFile && (
                        file.name.contains(LEGACY_MARKER, ignoreCase = true) ||
                            file.name.contains("webauthn", ignoreCase = true)
                        )
                ) {
                    candidates += file
                }
            }
            File(context.applicationInfo.dataDir, "databases").listFiles()?.forEach { file ->
                if (file.name.contains(LEGACY_MARKER, ignoreCase = true) ||
                    file.name.contains("webauthn", ignoreCase = true)
                ) {
                    candidates += file
                }
            }
        }
        candidates.forEach { runCatching { it.delete() } }
    }
}
