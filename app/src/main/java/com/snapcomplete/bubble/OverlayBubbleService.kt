package com.snapcomplete.bubble

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.Message
import android.util.Log
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Foreground service that manages the draggable floating bubble and a persistent
 * floating WebView panel for SnapComplete's live overlay.
 */
class OverlayBubbleService : Service() {

    companion object {
        private const val CHANNEL_ID = "snapcomplete_bubble_channel"
        private const val NOTIF_ID = 1001

        const val ACTION_START = "com.snapcomplete.bubble.ACTION_START"
        const val ACTION_STOP = "com.snapcomplete.bubble.ACTION_STOP"
        const val ACTION_TOGGLE_PANEL = "com.snapcomplete.bubble.ACTION_TOGGLE_PANEL"
        const val ACTION_RELOAD_SETTINGS = "com.snapcomplete.bubble.ACTION_RELOAD_SETTINGS"

        @Volatile
        var isRunning: Boolean = false
            private set

        private var stateListener: ((Boolean) -> Unit)? = null

        fun setStateListener(listener: ((Boolean) -> Unit)?) {
            stateListener = listener
        }

        fun start(context: Context) {
            val intent = Intent(context, OverlayBubbleService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, OverlayBubbleService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun toggle(context: Context) {
            if (isRunning) {
                stop(context)
            } else {
                start(context)
            }
        }
    }

    private lateinit var windowManager: WindowManager
    private lateinit var bubbleView: View
    private lateinit var bubbleParams: WindowManager.LayoutParams

    private lateinit var panelView: View
    private lateinit var panelParams: WindowManager.LayoutParams
    private lateinit var overlayWebView: WebView

    private lateinit var btnOpacity: TextView
    private lateinit var btnKeyboard: TextView

    private var isExpanded = false
    private var isKeyboardFocusable = false
    private var savedPanelWidth = 0
    private var savedPanelHeight = 0
    private var savedPanelX = 0
    private var savedPanelY = 0
    private var loadedUrl: String = ""

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        stateListener?.invoke(true)

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIF_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIF_ID, notification)
        }

        initPanelWindow()
        initBubbleWindow()
        applyCollapsedState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_PANEL -> togglePanel()
            ACTION_RELOAD_SETTINGS -> reloadFromPrefs()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        isRunning = false
        stateListener?.invoke(false)

        if (::bubbleView.isInitialized && bubbleView.isAttachedToWindow) {
            windowManager.removeView(bubbleView)
        }
        if (::panelView.isInitialized && panelView.isAttachedToWindow) {
            windowManager.removeView(panelView)
        }
        if (::overlayWebView.isInitialized) {
            CookieManager.getInstance().flush()
            overlayWebView.destroy()
        }
        super.onDestroy()
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun initBubbleWindow() {
        bubbleView = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)

        val sizePx = dp(56)
        val screenW = screenWidth()
        val screenH = screenHeight()
        val defaultX = screenW - sizePx - dp(12)
        val defaultY = (screenH * 0.35f).roundToInt()

        bubbleParams = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = Prefs.getBubbleX(this@OverlayBubbleService, defaultX).coerceIn(0, screenW - sizePx)
            y = Prefs.getBubbleY(this@OverlayBubbleService, defaultY).coerceIn(dp(24), screenH - sizePx - dp(24))
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false

        bubbleView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = bubbleParams.x
                    initialY = bubbleParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).roundToInt()
                    val dy = (event.rawY - initialTouchY).roundToInt()
                    if (!isDragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        isDragging = true
                    }
                    if (isDragging) {
                        val maxW = screenWidth() - sizePx
                        val maxH = screenHeight() - sizePx - dp(16)
                        bubbleParams.x = (initialX + dx).coerceIn(0, maxW)
                        bubbleParams.y = (initialY + dy).coerceIn(dp(16), maxH)
                        windowManager.updateViewLayout(bubbleView, bubbleParams)
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!isDragging) {
                        togglePanel()
                    } else {
                        // Snap horizontally to nearest screen edge
                        val maxW = screenWidth() - sizePx
                        val center = bubbleParams.x + sizePx / 2
                        bubbleParams.x = if (center < screenWidth() / 2) dp(8) else maxW - dp(8)
                        windowManager.updateViewLayout(bubbleView, bubbleParams)
                        Prefs.setBubblePos(this, bubbleParams.x, bubbleParams.y)
                    }
                    true
                }
                else -> false
            }
        }

        windowManager.addView(bubbleView, bubbleParams)
    }

    @SuppressLint("InflateParams", "ClickableViewAccessibility")
    private fun initPanelWindow() {
        panelView = LayoutInflater.from(this).inflate(R.layout.overlay_panel, null)
        overlayWebView = panelView.findViewById(R.id.overlayWebView)
        val topBar = panelView.findViewById<View>(R.id.panelTopBar)
        val resizeHandle = panelView.findViewById<ImageView>(R.id.resizeHandle)

        btnOpacity = panelView.findViewById(R.id.btnOpacity)
        val btnZoomOut = panelView.findViewById<TextView>(R.id.btnZoomOut)
        val btnZoomIn = panelView.findViewById<TextView>(R.id.btnZoomIn)
        btnKeyboard = panelView.findViewById(R.id.btnKeyboard)
        val btnReload = panelView.findViewById<ImageButton>(R.id.btnReload)
        val btnCollapse = panelView.findViewById<ImageButton>(R.id.btnCollapse)

        val screenW = screenWidth()
        val screenH = screenHeight()
        val defaultW = (screenW * 0.86f).roundToInt().coerceIn(dp(260), dp(420))
        val defaultH = (screenH * 0.48f).roundToInt().coerceIn(dp(240), dp(540))

        savedPanelWidth = Prefs.getPanelWidth(this, defaultW).coerceIn(dp(220), screenW - dp(16))
        savedPanelHeight = Prefs.getPanelHeight(this, defaultH).coerceIn(dp(200), screenH - dp(48))
        savedPanelX = Prefs.getPanelX(this, (screenW - savedPanelWidth) / 2)
            .coerceIn(0, (screenW - savedPanelWidth).coerceAtLeast(0))
        savedPanelY = Prefs.getPanelY(this, dp(56))
            .coerceIn(dp(16), (screenH - savedPanelHeight - dp(16)).coerceAtLeast(dp(16)))

        panelParams = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedPanelX
            y = savedPanelY
        }

        WebView.setWebContentsDebuggingEnabled(true)
        overlayWebView.setBackgroundColor(Color.parseColor("#11161D"))
        WebViewConfigurator.configure(
            this,
            overlayWebView,
            Prefs.getTextZoom(this),
            useDesktopUa = Prefs.isDesktopUaForOverlay(this)
        )
        WebViewConfigurator.installPipOverlayShim(overlayWebView)

        overlayWebView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                if (view != null) {
                    WebViewConfigurator.injectOverlayTweaks(
                        view,
                        Prefs.isCompactCssEnabled(this@OverlayBubbleService)
                    )
                    if (url?.contains("/play/matches/overlay") == true) {
                        WebViewConfigurator.autoLaunchOverlay(view)
                    }
                }
                CookieManager.getInstance().flush()
            }
        }
        overlayWebView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(cm: ConsoleMessage): Boolean {
                Log.d("SnapComplete", "${cm.messageLevel()}: ${cm.message()} (${cm.sourceId()}:${cm.lineNumber()})")
                return true
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                Log.d("SnapComplete", "onCreateWindow triggered (isDialog=$isDialog, isUserGesture=$isUserGesture)")
                val tempWebView = WebView(this@OverlayBubbleService)
                tempWebView.webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(
                        v: WebView?,
                        request: WebResourceRequest?
                    ): Boolean {
                        val targetUrl = request?.url?.toString()
                        Log.d("SnapComplete", "onCreateWindow targetUrl=$targetUrl")
                        if (!targetUrl.isNullOrBlank()) {
                            overlayWebView.loadUrl(targetUrl)
                        }
                        tempWebView.destroy()
                        return true
                    }
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport
                transport?.webView = tempWebView
                resultMsg?.sendToTarget()
                return true
            }
        }

        loadedUrl = Prefs.getOverlayUrl(this)
        overlayWebView.loadUrl(loadedUrl)

        updateAlphaUi(Prefs.getPanelAlpha(this))
        updateKeyboardUi()

        // Drag top bar to move panel
        var dragStartX = 0
        var dragStartY = 0
        var touchStartX = 0f
        var touchStartY = 0f
        topBar.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    dragStartX = panelParams.x
                    dragStartY = panelParams.y
                    touchStartX = event.rawX
                    touchStartY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchStartX).roundToInt()
                    val dy = (event.rawY - touchStartY).roundToInt()
                    val maxX = (screenWidth() - panelParams.width).coerceAtLeast(0)
                    val maxY = (screenHeight() - panelParams.height - dp(16)).coerceAtLeast(dp(16))
                    savedPanelX = (dragStartX + dx).coerceIn(0, maxX)
                    savedPanelY = (dragStartY + dy).coerceIn(dp(16), maxY)
                    panelParams.x = savedPanelX
                    panelParams.y = savedPanelY
                    windowManager.updateViewLayout(panelView, panelParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    Prefs.setPanelPos(this, savedPanelX, savedPanelY)
                    true
                }
                else -> false
            }
        }

        // Drag bottom-right corner to resize panel
        var resizeStartW = 0
        var resizeStartH = 0
        var resizeTouchX = 0f
        var resizeTouchY = 0f
        resizeHandle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    resizeStartW = panelParams.width
                    resizeStartH = panelParams.height
                    resizeTouchX = event.rawX
                    resizeTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - resizeTouchX).roundToInt()
                    val dy = (event.rawY - resizeTouchY).roundToInt()
                    val maxW = (screenWidth() - panelParams.x).coerceAtLeast(dp(220))
                    val maxH = (screenHeight() - panelParams.y - dp(16)).coerceAtLeast(dp(200))
                    savedPanelWidth = (resizeStartW + dx).coerceIn(dp(220), maxW)
                    savedPanelHeight = (resizeStartH + dy).coerceIn(dp(200), maxH)
                    panelParams.width = savedPanelWidth
                    panelParams.height = savedPanelHeight
                    windowManager.updateViewLayout(panelView, panelParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    Prefs.setPanelSize(this, savedPanelWidth, savedPanelHeight)
                    true
                }
                else -> false
            }
        }

        btnOpacity.setOnClickListener {
            val current = Prefs.getPanelAlpha(this)
            val next = when {
                current > 0.90f -> 0.85f
                current > 0.78f -> 0.70f
                else -> 1.0f
            }
            Prefs.setPanelAlpha(this, next)
            updateAlphaUi(next)
        }

        btnZoomOut.setOnClickListener {
            val next = (Prefs.getTextZoom(this) - 10).coerceIn(50, 150)
            Prefs.setTextZoom(this, next)
            overlayWebView.settings.textZoom = next
        }

        btnZoomIn.setOnClickListener {
            val next = (Prefs.getTextZoom(this) + 10).coerceIn(50, 150)
            Prefs.setTextZoom(this, next)
            overlayWebView.settings.textZoom = next
        }

        btnKeyboard.setOnClickListener {
            isKeyboardFocusable = !isKeyboardFocusable
            updateKeyboardUi()
            if (isExpanded) {
                applyExpandedState()
            }
        }

        btnReload.setOnClickListener {
            overlayWebView.reload()
        }

        btnCollapse.setOnClickListener {
            if (isExpanded) {
                togglePanel()
            }
        }

        windowManager.addView(panelView, panelParams)
    }

    private fun togglePanel() {
        isExpanded = !isExpanded
        if (isExpanded) {
            applyExpandedState()
        } else {
            applyCollapsedState()
        }
    }

    private fun applyExpandedState() {
        panelView.visibility = View.VISIBLE
        panelParams.width = savedPanelWidth
        panelParams.height = savedPanelHeight
        panelParams.x = savedPanelX
        panelParams.y = savedPanelY
        panelParams.flags = if (isKeyboardFocusable) {
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        }
        windowManager.updateViewLayout(panelView, panelParams)
    }

    private fun applyCollapsedState() {
        // Keep WebView mounted and View.INVISIBLE at 1x1 so JS/WebSockets stay active
        panelView.visibility = View.INVISIBLE
        panelParams.width = 1
        panelParams.height = 1
        panelParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        windowManager.updateViewLayout(panelView, panelParams)
    }

    private fun reloadFromPrefs() {
        WebViewConfigurator.configure(
            this,
            overlayWebView,
            Prefs.getTextZoom(this),
            useDesktopUa = Prefs.isDesktopUaForOverlay(this)
        )
        val url = Prefs.getOverlayUrl(this)
        if (url != loadedUrl) {
            loadedUrl = url
            overlayWebView.loadUrl(url)
        } else {
            overlayWebView.reload()
        }
    }

    private fun updateAlphaUi(alpha: Float) {
        panelView.alpha = alpha
        btnOpacity.text = "${(alpha * 100).roundToInt()}%"
    }

    private fun updateKeyboardUi() {
        btnKeyboard.setTextColor(
            ContextCompat.getColor(
                this,
                if (isKeyboardFocusable) R.color.accent_cyan else R.color.text_secondary
            )
        )
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notif_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notif_channel_desc)
            setShowBadge(false)
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openAppIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayBubbleService::class.java).apply { action = ACTION_TOGGLE_PANEL },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, OverlayBubbleService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bubble_logo)
            .setContentTitle("SnapComplete Bubble")
            .setContentText("Tap the floating bubble to toggle the overlay")
            .setOngoing(true)
            .setContentIntent(openAppIntent)
            .addAction(0, "Toggle Overlay", toggleIntent)
            .addAction(0, "Stop", stopIntent)
            .build()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()

    private fun screenWidth(): Int = resources.displayMetrics.widthPixels

    private fun screenHeight(): Int = resources.displayMetrics.heightPixels
}
