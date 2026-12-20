package com.plazamayor.qrview.tv

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.net.Network
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.content.edit
import androidx.core.graphics.toColorInt
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class TvKioskActivity : ComponentActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var rootContainer: FrameLayout
    private lateinit var webViewContainer: FrameLayout
    private lateinit var offlineOverlay: LinearLayout
    private lateinit var offlineDetailText: TextView
    private lateinit var retryButton: Button

    private var webView: WebView? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var connectivityManager: ConnectivityManager? = null
    private var isNetworkCallbackRegistered = false
    private var networkWasLost = false
    private var hasMainFrameError = false
    private var lastBackPressAtMs = 0L
    private var activeDialog: AlertDialog? = null

    private val retryLoadRunnable = Runnable {
        if (!isFinishing && !isDestroyed && hasMainFrameError) {
            Log.i(TAG, "Auto-retrying display URL load")
            loadDisplayUrl()
        }
    }

    private val networkReconnectRunnable = Runnable {
        if (isFinishing || isDestroyed) return@Runnable
        if (hasMainFrameError) {
            loadDisplayUrl()
        } else {
            triggerWebReconnect()
        }
    }

    private val keepAliveRunnable = object : Runnable {
        override fun run() {
            if (isFinishing || isDestroyed) return
            webView?.let { view ->
                view.onResume()
                view.resumeTimers()
            }
            applyImmersiveFullscreen()
            mainHandler.postDelayed(this, KEEP_ALIVE_INTERVAL_MS)
        }
    }

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onLost(network: Network) {
            networkWasLost = true
            Log.w(TAG, "Default network lost on TV")
        }

        override fun onAvailable(network: Network) {
            if (!networkWasLost && !hasMainFrameError) return
            networkWasLost = false
            Log.i(TAG, "Network available on TV; scheduling immediate reconnect")
            mainHandler.removeCallbacks(networkReconnectRunnable)
            mainHandler.postDelayed(networkReconnectRunnable, NETWORK_SETTLE_DELAY_MS)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)

        buildRootLayout()
        setContentView(rootContainer)
        applyImmersiveFullscreen()
        registerBackHandler()

        connectivityManager = getSystemService(ConnectivityManager::class.java)

        attachFreshWebView()
        loadDisplayUrl()
    }

    override fun onStart() {
        super.onStart()
        acquireLocks()
        registerNetworkWatchdog()
        mainHandler.removeCallbacks(keepAliveRunnable)
        mainHandler.postDelayed(keepAliveRunnable, KEEP_ALIVE_INTERVAL_MS)
    }

    override fun onResume() {
        super.onResume()
        applyImmersiveFullscreen()
        webView?.let { view ->
            view.onResume()
            view.resumeTimers()
            if (offlineOverlay.visibility != View.VISIBLE) {
                view.requestFocus()
            }
        }
    }

    override fun onPause() {
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onStop() {
        mainHandler.removeCallbacks(keepAliveRunnable)
        mainHandler.removeCallbacks(retryLoadRunnable)
        mainHandler.removeCallbacks(networkReconnectRunnable)
        unregisterNetworkWatchdog()
        releaseLocks()
        super.onStop()
    }

    override fun onDestroy() {
        activeDialog?.dismiss()
        activeDialog = null
        destroyWebView()
        super.onDestroy()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            applyImmersiveFullscreen()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return when (keyCode) {
            KeyEvent.KEYCODE_MENU,
            KeyEvent.KEYCODE_INFO,
            KeyEvent.KEYCODE_SETTINGS,
            -> {
                showKioskMenuDialog()
                true
            }
            else -> super.onKeyDown(keyCode, event)
        }
    }

    private fun registerBackHandler() {
        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    handleBackAction()
                }
            }
        )
    }

    private fun handleBackAction() {
        val now = SystemClock.elapsedRealtime()
        if ((now - lastBackPressAtMs) <= DOUBLE_BACK_WINDOW_MS) {
            lastBackPressAtMs = 0L
            showKioskMenuDialog()
        } else {
            lastBackPressAtMs = now
            Toast.makeText(this, R.string.kiosk_back_hint, Toast.LENGTH_SHORT).show()
        }
    }

    private fun applyImmersiveFullscreen() {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun buildRootLayout() {
        rootContainer = FrameLayout(this).apply {
            setBackgroundColor("#0F172A".toColorInt())
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        webViewContainer = FrameLayout(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        rootContainer.addView(webViewContainer)

        offlineOverlay = buildOfflineOverlay()
        rootContainer.addView(offlineOverlay)
    }

    private fun buildOfflineOverlay(): LinearLayout {
        val density = resources.displayMetrics.density
        fun dp(value: Int): Int = (value * density).toInt()

        val overlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor("#F20F172A".toColorInt())
            setPadding(dp(48), dp(32), dp(48), dp(32))
            visibility = View.GONE
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val badge = TextView(this).apply {
            setText(R.string.kiosk_badge_qr)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(16).toFloat()
                setColor("#16A34A".toColorInt())
            }
            layoutParams = LinearLayout.LayoutParams(dp(64), dp(64)).apply {
                bottomMargin = dp(20)
            }
        }

        val title = TextView(this).apply {
            setText(R.string.kiosk_offline_title)
            setTextColor("#F8FAFC".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(10)
            }
        }

        offlineDetailText = TextView(this).apply {
            setText(R.string.kiosk_offline_detail)
            setTextColor("#CBD5E1".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(28)
            }
        }

        val actionsRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        retryButton = Button(this).apply {
            setText(R.string.kiosk_retry_now)
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(24), dp(12), dp(24), dp(12))
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor("#16A34A".toColorInt())
            }
            setOnClickListener { loadDisplayUrl() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginEnd = dp(16)
            }
        }

        val menuButton = Button(this).apply {
            setText(R.string.kiosk_open_menu)
            setTextColor("#F8FAFC".toColorInt())
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(24), dp(12), dp(24), dp(12))
            isFocusable = true
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(10).toFloat()
                setColor("#334155".toColorInt())
            }
            setOnClickListener { showKioskMenuDialog() }
        }

        actionsRow.addView(retryButton)
        actionsRow.addView(menuButton)

        overlay.addView(badge)
        overlay.addView(title)
        overlay.addView(offlineDetailText)
        overlay.addView(actionsRow)
        return overlay
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun attachFreshWebView() {
        destroyWebView()

        val view = WebView(this).apply {
            setBackgroundColor("#0F172A".toColorInt())
            isFocusable = true
            isFocusableInTouchMode = true
            keepScreenOn = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )

            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            settings.cacheMode = WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.textZoom = 100
            settings.setSupportZoom(false)
            settings.builtInZoomControls = false
            settings.displayZoomControls = false
            settings.userAgentString = "${settings.userAgentString} PlazaMayorTvKiosk/1.0"

            addJavascriptInterface(QrViewTvBridge(), "QrViewTvBridge")
            webChromeClient = WebChromeClient()
            webViewClient = createKioskWebViewClient()
        }

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(view, false)

        webView = view
        webViewContainer.addView(view)
        view.requestFocus()
    }

    private fun createKioskWebViewClient(): WebViewClient = object : WebViewClient() {

        override fun shouldOverrideUrlLoading(
            view: WebView?,
            request: WebResourceRequest?
        ): Boolean {
            val targetUri = request?.url ?: return true
            val allowedHost = getConfiguredDisplayUrl().toUri().host
            val isAllowed = targetUri.scheme.equals("https", ignoreCase = true) &&
                !allowedHost.isNullOrBlank() &&
                targetUri.host.equals(allowedHost, ignoreCase = true)
            return !isAllowed
        }

        override fun onPageStarted(
            view: WebView?,
            url: String?,
            favicon: android.graphics.Bitmap?
        ) {
            super.onPageStarted(view, url, favicon)
            hasMainFrameError = false
            mainHandler.removeCallbacks(retryLoadRunnable)
        }

        override fun onPageFinished(view: WebView?, url: String?) {
            super.onPageFinished(view, url)
            CookieManager.getInstance().flush()
            if (!hasMainFrameError) {
                hideOfflineOverlay()
                view?.requestFocus()
            }
        }

        override fun onReceivedError(
            view: WebView?,
            request: WebResourceRequest?,
            error: WebResourceError?
        ) {
            super.onReceivedError(view, request, error)
            if (request?.isForMainFrame != true) return
            val detail = error?.description?.toString().orEmpty()
            Log.w(TAG, "Main frame load error: $detail")
            showOfflineOverlay(detail)
        }

        override fun onReceivedHttpError(
            view: WebView?,
            request: WebResourceRequest?,
            errorResponse: WebResourceResponse?
        ) {
            super.onReceivedHttpError(view, request, errorResponse)
            if (request?.isForMainFrame != true) return
            val code = errorResponse?.statusCode ?: return
            if (code >= 500) {
                Log.w(TAG, "Main frame HTTP $code error")
                showOfflineOverlay("Servidor respondió HTTP $code")
            }
        }

        override fun onRenderProcessGone(
            view: WebView?,
            detail: RenderProcessGoneDetail?
        ): Boolean {
            Log.e(
                TAG,
                "WebView render process gone (didCrash=${detail?.didCrash()}); recreating WebView"
            )
            mainHandler.post {
                if (isFinishing || isDestroyed) return@post
                attachFreshWebView()
                mainHandler.postDelayed({
                    if (!isFinishing && !isDestroyed) {
                        loadDisplayUrl()
                    }
                }, RENDER_CRASH_RECOVERY_DELAY_MS)
            }
            return true
        }
    }

    private fun destroyWebView() {
        webView?.let { existing ->
            existing.stopLoading()
            existing.removeJavascriptInterface("QrViewTvBridge")
            existing.webViewClient = WebViewClient()
            existing.webChromeClient = null
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.destroy()
        }
        webView = null
    }

    private fun loadDisplayUrl() {
        val targetUrl = getConfiguredDisplayUrl()
        hasMainFrameError = false
        mainHandler.removeCallbacks(retryLoadRunnable)
        webView?.loadUrl(targetUrl)
    }

    private fun triggerWebReconnect() {
        webView?.evaluateJavascript(
            "if (typeof window.__qrViewReconnect === 'function') { window.__qrViewReconnect(); }",
            null
        )
    }

    private fun showOfflineOverlay(technicalDetail: String) {
        hasMainFrameError = true
        val baseMessage = getString(R.string.kiosk_offline_detail)
        offlineDetailText.text = if (technicalDetail.isNotBlank()) {
            "$baseMessage\n($technicalDetail)"
        } else {
            baseMessage
        }
        offlineOverlay.visibility = View.VISIBLE
        retryButton.requestFocus()
        mainHandler.removeCallbacks(retryLoadRunnable)
        mainHandler.postDelayed(retryLoadRunnable, OFFLINE_RETRY_INTERVAL_MS)
    }

    private fun hideOfflineOverlay() {
        offlineOverlay.visibility = View.GONE
        mainHandler.removeCallbacks(retryLoadRunnable)
    }

    private fun showKioskMenuDialog() {
        activeDialog?.dismiss()
        val items = arrayOf(
            getString(R.string.kiosk_menu_reload),
            getString(R.string.kiosk_menu_reconnect),
            getString(R.string.kiosk_menu_change_url),
            getString(R.string.kiosk_menu_clear_session),
            getString(R.string.kiosk_menu_exit)
        )
        activeDialog = AlertDialog.Builder(this)
            .setTitle(R.string.kiosk_menu_title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> loadDisplayUrl()
                    1 -> triggerWebReconnect()
                    2 -> showChangeUrlDialog()
                    3 -> clearSessionAndReload()
                    4 -> finish()
                }
            }
            .setNegativeButton(R.string.kiosk_cancel, null)
            .show()
    }

    private fun showChangeUrlDialog() {
        activeDialog?.dismiss()
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(getConfiguredDisplayUrl())
            setSelection(text.length)
        }
        activeDialog = AlertDialog.Builder(this)
            .setTitle(R.string.kiosk_url_dialog_title)
            .setView(input)
            .setPositiveButton(R.string.kiosk_url_save) { _, _ ->
                val normalized = normalizeDisplayUrl(input.text.toString())
                if (normalized != null) {
                    saveConfiguredDisplayUrl(normalized)
                    loadDisplayUrl()
                } else {
                    Toast.makeText(
                        this,
                        R.string.kiosk_invalid_url,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .setNeutralButton(R.string.kiosk_url_reset) { _, _ ->
                saveConfiguredDisplayUrl(DEFAULT_DISPLAY_URL)
                loadDisplayUrl()
            }
            .setNegativeButton(R.string.kiosk_cancel, null)
            .show()
    }

    private fun clearSessionAndReload() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.removeAllCookies {
            cookieManager.flush()
            webView?.clearCache(true)
            loadDisplayUrl()
        }
    }

    private fun getConfiguredDisplayUrl(): String {
        val prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE)
        val saved = prefs.getString(KEY_DISPLAY_URL, null)
        return normalizeDisplayUrl(saved) ?: DEFAULT_DISPLAY_URL
    }

    private fun saveConfiguredDisplayUrl(url: String) {
        getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit {
            putString(KEY_DISPLAY_URL, url)
        }
    }

    private fun normalizeDisplayUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val withScheme = if (trimmed.startsWith("https://", ignoreCase = true)) {
            trimmed
        } else if (!trimmed.contains("://")) {
            "https://$trimmed"
        } else {
            return null
        }
        val parsed = withScheme.toUri()
        if (!parsed.scheme.equals("https", ignoreCase = true) || parsed.host.isNullOrBlank()) {
            return null
        }
        return if (parsed.getQueryParameter("tvkiosk") == null) {
            parsed.buildUpon().appendQueryParameter("tvkiosk", "1").build().toString()
        } else {
            parsed.toString()
        }
    }

    @SuppressLint("WakelockTimeout")
    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val powerManager = getSystemService(PowerManager::class.java)
                wakeLock = powerManager?.newWakeLock(
                    PowerManager.PARTIAL_WAKE_LOCK,
                    "PlazaMayorQrTv::KioskCpuLock"
                )?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire()
            }
        } catch (err: Exception) {
            Log.w(TAG, "Unable to acquire WakeLock", err)
        }

        try {
            if (wifiLock == null) {
                val wifiManager = applicationContext.getSystemService(WifiManager::class.java)
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wifiManager?.createWifiLock(mode, "PlazaMayorQrTv::KioskWifiLock")?.apply {
                    setReferenceCounted(false)
                }
            }
            if (wifiLock?.isHeld == false) {
                wifiLock?.acquire()
            }
        } catch (err: Exception) {
            Log.w(TAG, "Unable to acquire WifiLock", err)
        }
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
            }
        } catch (err: Exception) {
            Log.w(TAG, "Error releasing WakeLock", err)
        }
        try {
            if (wifiLock?.isHeld == true) {
                wifiLock?.release()
            }
        } catch (err: Exception) {
            Log.w(TAG, "Error releasing WifiLock", err)
        }
    }

    private fun registerNetworkWatchdog() {
        if (isNetworkCallbackRegistered) return
        try {
            connectivityManager?.registerDefaultNetworkCallback(networkCallback)
            isNetworkCallbackRegistered = true
        } catch (err: Exception) {
            Log.w(TAG, "Could not register NetworkCallback", err)
        }
    }

    private fun unregisterNetworkWatchdog() {
        if (!isNetworkCallbackRegistered) return
        try {
            connectivityManager?.unregisterNetworkCallback(networkCallback)
        } catch (err: Exception) {
            Log.w(TAG, "Could not unregister NetworkCallback", err)
        } finally {
            isNetworkCallbackRegistered = false
        }
    }

    private class QrViewTvBridge {
        @Suppress("unused")
        @JavascriptInterface
        fun isKiosk(): Boolean = true

        @Suppress("unused")
        @JavascriptInterface
        fun flushCookies() {
            CookieManager.getInstance().flush()
        }
    }

    companion object {
        private const val TAG = "TvKioskActivity"
        private const val PREFS_NAME = "tv_kiosk_prefs"
        private const val KEY_DISPLAY_URL = "display_url"
        private const val DEFAULT_DISPLAY_URL =
            "https://qr-view-plaza-mayor-630e917e03fe.herokuapp.com/?tvkiosk=1"
        private const val KEEP_ALIVE_INTERVAL_MS = 45_000L
        private const val OFFLINE_RETRY_INTERVAL_MS = 10_000L
        private const val NETWORK_SETTLE_DELAY_MS = 1_500L
        private const val RENDER_CRASH_RECOVERY_DELAY_MS = 1_500L
        private const val DOUBLE_BACK_WINDOW_MS = 2_000L
    }
}
