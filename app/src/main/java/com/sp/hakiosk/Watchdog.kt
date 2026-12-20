package com.sp.hakiosk

import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * Keeps the dashboard alive:
 * - main-frame load error or HTTP 5xx -> reload after 30 s
 * - WebView renderer crash -> recreate the WebView
 * - network back after a loss -> reload
 * - JS heartbeat every 60 s (only while visible) -> recreate the WebView if it does not answer
 */
class Watchdog(private val act: KioskActivity) {
    private val h = Handler(Looper.getMainLooper())
    private val cm = act.getSystemService(ConnectivityManager::class.java)
    private var networkLost = false
    private var heartbeatAnswered = true

    private val reloadRunnable = Runnable { act.reload() }

    private val heartbeat = object : Runnable {
        override fun run() {
            val web = act.webView
            if (act.isVisible && web != null) {
                heartbeatAnswered = false
                web.evaluateJavascript("1") { heartbeatAnswered = true }
                h.postDelayed({
                    if (!heartbeatAnswered) {
                        Log.w(Kiosk.TAG, "WebView not responding, recreating")
                        act.recreateWebView()
                    }
                }, 10_000)
            }
            h.postDelayed(this, 60_000)
        }
    }

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            networkLost = true
        }

        override fun onAvailable(network: Network) {
            if (networkLost) {
                networkLost = false
                h.post {
                    h.removeCallbacks(reloadRunnable)
                    h.postDelayed(reloadRunnable, 3000)
                }
            }
        }
    }

    val client = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            h.removeCallbacks(reloadRunnable)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            view.evaluateJavascript(ACTIVITY_JS, null)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) {
                Log.w(Kiosk.TAG, "load error ${error.errorCode} ${error.description}")
                scheduleReload()
            }
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, resp: WebResourceResponse) {
            if (request.isForMainFrame && resp.statusCode >= 500) {
                Log.w(Kiosk.TAG, "HTTP ${resp.statusCode}")
                scheduleReload()
            }
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            Log.w(Kiosk.TAG, "WebView renderer gone, recreating")
            h.post { act.recreateWebView() }
            return true
        }
    }

    private companion object {
        const val ACTIVITY_JS = "(function(){if(window.__spk)return;window.__spk=1;var t=0;" +
            "function a(){var n=Date.now();if(n-t>2000){t=n;try{SPKiosk.activity()}catch(e){}}}" +
            "['keydown','input','focusin'].forEach(function(e){document.addEventListener(e,a,true)});})();"
    }

    fun scheduleReload() {
        h.removeCallbacks(reloadRunnable)
        h.postDelayed(reloadRunnable, 30_000)
    }

    fun start() {
        cm.registerDefaultNetworkCallback(netCallback)
        h.postDelayed(heartbeat, 60_000)
    }

    fun stop() {
        try { cm.unregisterNetworkCallback(netCallback) } catch (_: Exception) {}
        h.removeCallbacksAndMessages(null)
    }
}
