package com.sp.hakiosk

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast

/** The kiosk: full-screen WebView on the Home Assistant dashboard. Also the HOME activity. */
class KioskActivity : Activity(), KioskUi {
    private lateinit var root: FrameLayout
    private lateinit var blackoutView: View
    private lateinit var watchdog: Watchdog

    var webView: WebView? = null
        private set
    var isVisible = false
        private set

    private var cornerTaps = 0
    private var firstTapAt = 0L
    private var swallowTouch = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)

        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        blackoutView = View(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }
        watchdog = Watchdog(this)
        setContentView(root)
        createWebView()
        root.addView(blackoutView, FrameLayout.LayoutParams(MATCH, MATCH))

        Kiosk.ui = this
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        KioskService.start(this)
        applyBrightness()
        loadUrl(Kiosk.config.url)
        watchdog.start()
    }

    override fun onResume() {
        super.onResume()
        isVisible = true
        Kiosk.paused = false
        hideSystemUi()
        if (!Kiosk.config.isConfigured) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        Kiosk.screen.reschedule()
    }

    override fun onPause() {
        super.onPause()
        isVisible = false
        CookieManager.getInstance().flush()
    }

    override fun onDestroy() {
        watchdog.stop()
        if (Kiosk.ui === this) Kiosk.ui = null
        webView?.destroy()
        webView = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val w = webView
        if (w != null && w.canGoBack()) w.goBack()
        // otherwise ignore: this is a kiosk
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemUi()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            if (!Kiosk.screen.isOn) {
                // First touch only wakes the screen; it must not press anything on the dashboard.
                Kiosk.screen.turnOn()
                swallowTouch = true
                return true
            }
            swallowTouch = false
            Kiosk.screen.userActivity()
            checkSecretCorner(ev)
        }
        if (swallowTouch) {
            if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
                swallowTouch = false
            }
            return true
        }
        return super.dispatchTouchEvent(ev)
    }

    /** 5 taps in the top-left corner within 3 s -> PIN -> settings. */
    private fun checkSecretCorner(ev: MotionEvent) {
        val size = 80 * resources.displayMetrics.density
        if (ev.x > size || ev.y > size) return
        val now = SystemClock.elapsedRealtime()
        if (now - firstTapAt > 3000) {
            firstTapAt = now
            cornerTaps = 0
        }
        if (++cornerTaps >= 5) {
            cornerTaps = 0
            askPin()
        }
    }

    private fun askPin() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "PIN"
        }
        AlertDialog.Builder(this)
            .setTitle("SP HA Kiosk")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                if (input.text.toString() == Kiosk.config.pin) {
                    startActivity(Intent(this, SettingsActivity::class.java))
                } else {
                    Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView() {
        val w = WebView(this)
        w.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            setSupportZoom(false)
            builtInZoomControls = false
            displayZoomControls = false
            userAgentString = "$userAgentString SPHAKiosk/${BuildConfig.VERSION_NAME}"
        }
        CookieManager.getInstance().setAcceptCookie(true)
        w.webViewClient = watchdog.client
        // Typing on the soft keyboard bypasses dispatchTouchEvent: the page reports it instead.
        w.addJavascriptInterface(object {
            @JavascriptInterface
            fun activity() {
                Kiosk.main.post { Kiosk.screen.userActivity() }
            }
        }, "SPKiosk")
        w.webChromeClient = WebChromeClient()
        w.setBackgroundColor(Color.BLACK)
        w.overScrollMode = View.OVER_SCROLL_NEVER
        w.isHapticFeedbackEnabled = false
        w.setOnLongClickListener { true } // no text selection / context menu
        root.addView(w, 0, FrameLayout.LayoutParams(MATCH, MATCH))
        webView = w
    }

    fun recreateWebView() {
        webView?.let {
            root.removeView(it)
            it.destroy()
        }
        webView = null
        createWebView()
        loadUrl(Kiosk.config.url)
    }

    private fun hideSystemUi() {
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            or View.SYSTEM_UI_FLAG_FULLSCREEN
            or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            or View.SYSTEM_UI_FLAG_LAYOUT_STABLE)
    }

    // ---- KioskUi ----

    override fun loadUrl(url: String) {
        webView?.loadUrl(url.ifBlank { "about:blank" })
    }

    override fun reload() {
        val w = webView ?: return
        val current = w.url
        if (current.isNullOrBlank() || current == "about:blank") loadUrl(Kiosk.config.url) else w.reload()
    }

    override fun applyBrightness() {
        if (blackoutView.visibility == View.VISIBLE) return
        window.attributes = window.attributes.apply {
            screenBrightness = Kiosk.config.brightness.coerceIn(1, 255) / 255f
        }
    }

    override fun setBlackout(on: Boolean) {
        blackoutView.visibility = if (on) View.VISIBLE else View.GONE
        if (on) {
            window.attributes = window.attributes.apply { screenBrightness = 0f }
        } else {
            applyBrightness()
        }
    }

    private companion object {
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    }
}
