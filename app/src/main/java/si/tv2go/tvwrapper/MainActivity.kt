package si.tv2go.tvwrapper

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.min

class MainActivity : AppCompatActivity() {

    companion object {
        private const val TARGET_URL = "https://tv2go.t-2.net/"
        private const val PREFS_NAME = "tv2go_tv_prefs"
        private const val KEY_CURSOR_MODE = "cursor_mode"
        private const val KEY_DESKTOP_UA = "desktop_ua"
        private const val KEY_TEXT_ZOOM = "text_zoom"

        private const val DESKTOP_UA =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        private const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Google TV Streamer) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }

    private lateinit var webView: WebView
    private lateinit var fullscreenContainer: FrameLayout
    private lateinit var cursorOverlay: CursorOverlayView
    private lateinit var quickMenuOverlay: FrameLayout
    private lateinit var progressBar: ProgressBar

    private lateinit var btnToggleMode: Button
    private lateinit var btnToggleUserAgent: Button
    private lateinit var btnCycleZoom: Button

    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var isCursorMode = true
    private var isDesktopUa = true
    private var textZoom = 115

    private val backHandler = Handler(Looper.getMainLooper())
    private var backLongPressTriggered = false
    private var lastBackPressTime = 0L

    private val backLongPressRunnable = Runnable {
        backLongPressTriggered = true
        cursorOverlay.stopMovement()
        toggleQuickMenu()
    }

    private var heldLeft = false
    private var heldRight = false
    private var heldUp = false
    private var heldDown = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableImmersiveMode()

        loadPreferences()
        bindViews()
        setupWebView()
        setupMenuActions()

        cursorOverlay.setCursorModeEnabled(isCursorMode)
        cursorOverlay.onEdgeScroll = { dx, dy ->
            scrollWebViewAtCursor(dx, dy)
        }

        if (savedInstanceState != null) {
            webView.restoreState(savedInstanceState)
        } else {
            webView.loadUrl(TARGET_URL)
        }

        Toast.makeText(
            this,
            "Namig: Dolg pritisk na NAZAJ odpre TV meni",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun loadPreferences() {
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        isCursorMode = prefs.getBoolean(KEY_CURSOR_MODE, true)
        isDesktopUa = prefs.getBoolean(KEY_DESKTOP_UA, true)
        textZoom = prefs.getInt(KEY_TEXT_ZOOM, 115)
    }

    private fun savePreferences() {
        getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_CURSOR_MODE, isCursorMode)
            .putBoolean(KEY_DESKTOP_UA, isDesktopUa)
            .putInt(KEY_TEXT_ZOOM, textZoom)
            .apply()
    }

    private fun bindViews() {
        webView = findViewById(R.id.webView)
        fullscreenContainer = findViewById(R.id.fullscreenContainer)
        cursorOverlay = findViewById(R.id.cursorOverlay)
        quickMenuOverlay = findViewById(R.id.quickMenuOverlay)
        progressBar = findViewById(R.id.progressBar)

        btnToggleMode = findViewById(R.id.btnToggleMode)
        btnToggleUserAgent = findViewById(R.id.btnToggleUserAgent)
        btnCycleZoom = findViewById(R.id.btnCycleZoom)

        updateMenuLabels()
    }

    private fun createMenuButtonDrawable(): StateListDrawable {
        val d = resources.displayMetrics.density
        val focused = GradientDrawable().apply {
            setColor(Color.parseColor("#FF6600"))
            cornerRadius = 10f * d
            setStroke((2f * d).toInt(), Color.WHITE)
        }
        val pressed = GradientDrawable().apply {
            setColor(Color.parseColor("#CC5200"))
            cornerRadius = 10f * d
        }
        val normal = GradientDrawable().apply {
            setColor(Color.parseColor("#2A2F38"))
            cornerRadius = 10f * d
            setStroke((1f * d).toInt(), Color.parseColor("#40FFFFFF"))
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_focused), focused)
            addState(intArrayOf(android.R.attr.state_pressed), pressed)
            addState(intArrayOf(), normal)
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(webView, true)

        webView.setBackgroundColor(Color.BLACK)
        webView.isFocusable = true
        webView.isFocusableInTouchMode = true

        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = false
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = if (isDesktopUa) DESKTOP_UA else MOBILE_UA
            textZoom = this@MainActivity.textZoom
        }

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                val url = request?.url?.toString() ?: return false
                return if (url.contains("t-2.net")) {
                    false
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Zunanja povezava blokirana: $url",
                        Toast.LENGTH_SHORT
                    ).show()
                    true
                }
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                CookieManager.getInstance().flush()
                injectTvEnhancements()
            }
        }

        webView.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (newProgress < 100) {
                    progressBar.visibility = View.VISIBLE
                    progressBar.progress = newProgress
                } else {
                    progressBar.visibility = View.GONE
                }
            }

            override fun onPermissionRequest(request: PermissionRequest) {
                val drmResources = request.resources.filter {
                    it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                }.toTypedArray()

                if (drmResources.isNotEmpty()) {
                    runOnUiThread {
                        request.grant(drmResources)
                    }
                } else {
                    super.onPermissionRequest(request)
                }
            }

            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (customView != null) {
                    callback?.onCustomViewHidden()
                    return
                }
                customView = view
                customViewCallback = callback
                fullscreenContainer.addView(view)
                fullscreenContainer.visibility = View.VISIBLE
                webView.visibility = View.GONE
                enableImmersiveMode()
            }

            override fun onHideCustomView() {
                customView?.let {
                    fullscreenContainer.removeView(it)
                    customView = null
                }
                fullscreenContainer.visibility = View.GONE
                webView.visibility = View.VISIBLE
                customViewCallback?.onCustomViewHidden()
                customViewCallback = null
                enableImmersiveMode()
            }
        }
    }

    private fun injectTvEnhancements() {
        val css = "*:focus, *:focus-visible { outline: 3px solid #FF6600 !important; outline-offset: 2px !important; box-shadow: 0 0 14px rgba(255, 102, 0, 0.85) !important; } body { -webkit-user-select: none; user-select: none; } input, textarea { -webkit-user-select: text !important; user-select: text !important; }"
        val js = "(function() {" +
            "if (!document.getElementById('tv2go-tv-style')) {" +
            "var style = document.createElement('style');" +
            "style.id = 'tv2go-tv-style';" +
            "style.innerHTML = '" + css + "';" +
            "document.head.appendChild(style);" +
            "}" +
            "window.__tvScrollAt = function(normX, normY, dx, dy) {" +
            "var cssX = Math.max(0, Math.min(window.innerWidth - 1, normX * window.innerWidth));" +
            "var cssY = Math.max(0, Math.min(window.innerHeight - 1, normY * window.innerHeight));" +
            "var el = document.elementFromPoint(cssX, cssY);" +
            "while (el && el !== document.body && el !== document.documentElement) {" +
            "var st = window.getComputedStyle(el);" +
            "var canScrollY = (st.overflowY === 'auto' || st.overflowY === 'scroll') && el.scrollHeight > el.clientHeight;" +
            "var canScrollX = (st.overflowX === 'auto' || st.overflowX === 'scroll') && el.scrollWidth > el.clientWidth;" +
            "if ((dy !== 0 && canScrollY) || (dx !== 0 && canScrollX)) {" +
            "el.scrollBy({ left: dx, top: dy, behavior: 'auto' });" +
            "return;" +
            "}" +
            "el = el.parentElement;" +
            "}" +
            "window.scrollBy({ left: dx, top: dy, behavior: 'auto' });" +
            "};" +
            "})();"

        webView.evaluateJavascript(js, null)
    }

    private fun scrollWebViewAtCursor(dx: Int, dy: Int) {
        if (customView != null) return
        val w = webView.width.toFloat()
        val h = webView.height.toFloat()
        if (w <= 0 || h <= 0) return

        val normX = (cursorOverlay.cursorX / w).coerceIn(0f, 1f)
        val normY = (cursorOverlay.cursorY / h).coerceIn(0f, 1f)
        val cssDx = (dx / resources.displayMetrics.density).toInt()
        val cssDy = (dy / resources.displayMetrics.density).toInt()

        webView.evaluateJavascript(
            "if(window.__tvScrollAt){window.__tvScrollAt($normX,$normY,$cssDx,$cssDy);}",
            null
        )
    }

    private fun setupMenuActions() {
        val btnReload = findViewById<Button>(R.id.btnReload)
        val btnHome = findViewById<Button>(R.id.btnHome)
        val btnCloseMenu = findViewById<Button>(R.id.btnCloseMenu)
        val btnExitApp = findViewById<Button>(R.id.btnExitApp)

        listOf(
            btnToggleMode, btnToggleUserAgent, btnCycleZoom,
            btnReload, btnHome, btnCloseMenu, btnExitApp
        ).forEach { it.background = createMenuButtonDrawable() }

        btnToggleMode.setOnClickListener {
            isCursorMode = !isCursorMode
            cursorOverlay.setCursorModeEnabled(isCursorMode)
            savePreferences()
            updateMenuLabels()
            closeQuickMenu()
        }

        btnToggleUserAgent.setOnClickListener {
            isDesktopUa = !isDesktopUa
            webView.settings.userAgentString = if (isDesktopUa) DESKTOP_UA else MOBILE_UA
            savePreferences()
            updateMenuLabels()
            closeQuickMenu()
            webView.reload()
        }

        btnCycleZoom.setOnClickListener {
            textZoom = when (textZoom) {
                100 -> 115
                115 -> 130
                else -> 100
            }
            webView.settings.textZoom = textZoom
            savePreferences()
            updateMenuLabels()
        }

        btnReload.setOnClickListener {
            closeQuickMenu()
            webView.reload()
        }

        btnHome.setOnClickListener {
            closeQuickMenu()
            webView.loadUrl(TARGET_URL)
        }

        btnCloseMenu.setOnClickListener {
            closeQuickMenu()
        }

        btnExitApp.setOnClickListener {
            finish()
        }
    }

    private fun updateMenuLabels() {
        btnToggleMode.text = if (isCursorMode) {
            "Upravljanje: Miška (Kazalec)"
        } else {
            "Upravljanje: D-pad Fokus"
        }

        btnToggleUserAgent.text = if (isDesktopUa) {
            "Prikaz: Namizni (Desktop 16:9)"
        } else {
            "Prikaz: Mobilni"
        }

        btnCycleZoom.text = "Velikost pisave: $textZoom%"
    }

    private fun toggleQuickMenu() {
        if (quickMenuOverlay.visibility == View.VISIBLE) {
            closeQuickMenu()
        } else {
            openQuickMenu()
        }
    }

    private fun openQuickMenu() {
        clearHeldDirections()
        quickMenuOverlay.visibility = View.VISIBLE
        btnToggleMode.requestFocus()
    }

    private fun closeQuickMenu() {
        quickMenuOverlay.visibility = View.GONE
        webView.requestFocus()
        if (isCursorMode) cursorOverlay.wakeUp()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val keyCode = event.keyCode

        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (event.repeatCount == 0) {
                    backLongPressTriggered = false
                    backHandler.postDelayed(backLongPressRunnable, 500)
                }
                return true
            } else if (event.action == KeyEvent.ACTION_UP) {
                backHandler.removeCallbacks(backLongPressRunnable)
                if (!backLongPressTriggered) {
                    handleShortBack()
                }
                return true
            }
        }

        if (keyCode == KeyEvent.KEYCODE_MENU && event.action == KeyEvent.ACTION_UP) {
            toggleQuickMenu()
            return true
        }

        if (quickMenuOverlay.visibility == View.VISIBLE) {
            return super.dispatchKeyEvent(event)
        }

        if (isCursorMode) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    updateDirectionState(keyCode, event.action == KeyEvent.ACTION_DOWN)
                    return true
                }

                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        cursorOverlay.wakeUp()
                        return true
                    } else if (event.action == KeyEvent.ACTION_UP) {
                        dispatchTouchClick(cursorOverlay.cursorX, cursorOverlay.cursorY)
                        return true
                    }
                }
            }
        }

        return super.dispatchKeyEvent(event)
    }

    private fun updateDirectionState(keyCode: Int, isDown: Boolean) {
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> heldLeft = isDown
            KeyEvent.KEYCODE_DPAD_RIGHT -> heldRight = isDown
            KeyEvent.KEYCODE_DPAD_UP -> heldUp = isDown
            KeyEvent.KEYCODE_DPAD_DOWN -> heldDown = isDown
        }
        val dx = (if (heldRight) 1 else 0) - (if (heldLeft) 1 else 0)
        val dy = (if (heldDown) 1 else 0) - (if (heldUp) 1 else 0)
        cursorOverlay.setDirection(dx, dy)
    }

    private fun clearHeldDirections() {
        heldLeft = false
        heldRight = false
        heldUp = false
        heldDown = false
        cursorOverlay.stopMovement()
    }

    private fun dispatchTouchClick(x: Float, y: Float) {
        cursorOverlay.wakeUp()
        val targetView: View = customView ?: webView
        val downTime = SystemClock.uptimeMillis()

        val downEvent = MotionEvent.obtain(
            downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0
        )
        val upEvent = MotionEvent.obtain(
            downTime, downTime + 45, MotionEvent.ACTION_UP, x, y, 0
        )

        targetView.dispatchTouchEvent(downEvent)
        targetView.dispatchTouchEvent(upEvent)

        downEvent.recycle()
        upEvent.recycle()
    }

    private fun handleShortBack() {
        if (quickMenuOverlay.visibility == View.VISIBLE) {
            closeQuickMenu()
            return
        }
        if (customView != null) {
            webView.webChromeClient?.onHideCustomView()
            return
        }
        if (webView.canGoBack()) {
            webView.goBack()
            return
        }

        val now = System.currentTimeMillis()
        if (now - lastBackPressTime < 2000) {
            finish()
        } else {
            lastBackPressTime = now
            Toast.makeText(
                this,
                "Pritisnite NAZAJ še enkrat za izhod (ali pridržite za meni)",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun enableImmersiveMode() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        webView.saveState(outState)
    }

    override fun onPause() {
        super.onPause()
        clearHeldDirections()
        CookieManager.getInstance().flush()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) enableImmersiveMode()
    }

    override fun onDestroy() {
        backHandler.removeCallbacks(backLongPressRunnable)
        webView.destroy()
        super.onDestroy()
    }
}

class CursorOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    var cursorX: Float = 0f
        private set
    var cursorY: Float = 0f
        private set

    var onEdgeScroll: ((dx: Int, dy: Int) -> Unit)? = null

    private var cursorEnabled = true
    private var initialized = false

    private var dirX = 0
    private var dirY = 0
    private var moveFrames = 0
    private var isMoving = false

    private val density = resources.displayMetrics.density
    private val edgeMarginPx = 48f * density
    private val maxSpeedPx = 22f * density
    private val minSpeedPx = 6f * density

    private val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF6600")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        setShadowLayer(6f * density, 0f, 0f, Color.BLACK)
    }

    private val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E6FFFFFF")
        style = Paint.Style.FILL
    }

    private val centerDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FF6600")
        style = Paint.Style.FILL
    }

    private val hideHandler = Handler(Looper.getMainLooper())
    private val hideRunnable = Runnable {
        animate().alpha(0f).setDuration(350).start()
    }

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isMoving || !cursorEnabled) return

            moveFrames++
            val accel = min(1f, moveFrames / 22f)
            val speed = minSpeedPx + (maxSpeedPx - minSpeedPx) * accel

            val prevX = cursorX
            val prevY = cursorY

            cursorX = (cursorX + dirX * speed).coerceIn(0f, width.toFloat())
            cursorY = (cursorY + dirY * speed).coerceIn(0f, height.toFloat())

            var scrollDx = 0
            var scrollDy = 0
            val scrollStep = (18f * density * (0.6f + accel)).toInt()

            if (dirY < 0 && cursorY <= edgeMarginPx) {
                scrollDy = -scrollStep
            } else if (dirY > 0 && cursorY >= height - edgeMarginPx) {
                scrollDy = scrollStep
            }

            if (dirX < 0 && cursorX <= edgeMarginPx) {
                scrollDx = -scrollStep
            } else if (dirX > 0 && cursorX >= width - edgeMarginPx) {
                scrollDx = scrollStep
            }

            if (scrollDx != 0 || scrollDy != 0) {
                onEdgeScroll?.invoke(scrollDx, scrollDy)
            }

            if (prevX != cursorX || prevY != cursorY) {
                invalidate()
            }

            postOnAnimation(this)
        }
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        alpha = 0f
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (!initialized && w > 0 && h > 0) {
            cursorX = w / 2f
            cursorY = h / 2f
            initialized = true
        }
    }

    fun setCursorModeEnabled(enabled: Boolean) {
        cursorEnabled = enabled
        if (!enabled) {
            stopMovement()
            animate().alpha(0f).setDuration(150).start()
        } else {
            wakeUp()
        }
    }

    fun wakeUp() {
        if (!cursorEnabled) return
        hideHandler.removeCallbacks(hideRunnable)
        if (alpha < 1f) {
            animate().alpha(1f).setDuration(150).start()
        }
        hideHandler.postDelayed(hideRunnable, 4000)
    }

    fun setDirection(dx: Int, dy: Int) {
        if (!cursorEnabled) return
        wakeUp()

        if (dx == 0 && dy == 0) {
            stopMovement()
            return
        }

        val wasMoving = isMoving
        dirX = dx
        dirY = dy
        if (!wasMoving) {
            isMoving = true
            moveFrames = 0
            postOnAnimation(frameRunnable)
        }
    }

    fun stopMovement() {
        isMoving = false
        dirX = 0
        dirY = 0
        moveFrames = 0
        removeCallbacks(frameRunnable)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!cursorEnabled || !initialized) return

        val radius = 11f * density
        canvas.drawCircle(cursorX, cursorY, radius, innerPaint)
        canvas.drawCircle(cursorX, cursorY, radius, outerPaint)
        canvas.drawCircle(cursorX, cursorY, 3f * density, centerDotPaint)
    }
}
