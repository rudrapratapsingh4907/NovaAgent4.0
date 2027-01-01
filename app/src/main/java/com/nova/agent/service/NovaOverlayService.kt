package com.nova.agent.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nova.agent.MainActivity
import com.nova.agent.NovaApplication
import com.nova.agent.R
import com.nova.agent.agent.AgentController
import com.nova.agent.data.AgentPhase
import com.nova.agent.data.InputSource
import com.nova.agent.data.LiveAgentState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs

class NovaOverlayService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())

    private lateinit var controller: AgentController
    private var windowManager: WindowManager? = null
    private var rootContainer: LinearLayout? = null
    private var orbView: TextView? = null
    private var statusCard: LinearLayout? = null
    private var titleText: TextView? = null
    private var detailText: TextView? = null
    private var actionRow: LinearLayout? = null
    private var confirmRow: LinearLayout? = null
    private var primaryActionBtn: TextView? = null
    private var orbParams: WindowManager.LayoutParams? = null

    private var cardExpanded = false
    private var collapseRunnable: Runnable? = null

    override fun onCreate() {
        super.onCreate()
        controller = (application as NovaApplication).controller
        _isRunning.value = true
        createNotificationChannel()
        startForegroundSafe()
        setupOverlayIfPermitted()
        observeAgentState()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SPEAK -> {
                controller.toggleListening(InputSource.OVERLAY)
                expandCard(autoCollapse = false)
            }
            ACTION_STOP_TASK -> {
                controller.cancelActiveTask()
            }
            ACTION_TOGGLE_WAKE -> {
                val cur = controller.settings.value
                val next = cur.copy(wakeWordEnabled = !cur.wakeWordEnabled)
                controller.saveSettings(next)
                updateNotification(controller.liveState.value)
            }
            ACTION_STOP_SERVICE -> {
                val cur = controller.settings.value
                controller.saveSettings(cur.copy(overlayEnabled = false, wakeWordEnabled = false))
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_OVERLAY -> {
                setupOverlayIfPermitted()
                controller.syncWakeWordService(controller.settings.value.wakeWordEnabled)
            }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        controller.syncWakeWordService(false)
        removeOverlay()
        serviceScope.cancel()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun startForegroundSafe() {
        val notification = buildNotification(controller.liveState.value)
        val hasMic = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val type = when {
                hasMic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                hasMic -> ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                else -> 0
            }
            runCatching {
                startForeground(NOTIFICATION_ID, notification, type)
            }.onFailure {
                startForeground(NOTIFICATION_ID, notification)
            }
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun observeAgentState() {
        serviceScope.launch {
            controller.liveState.collect { state ->
                renderState(state)
                updateNotification(state)
            }
        }
        serviceScope.launch {
            controller.settings.collect { settings ->
                controller.syncWakeWordService(settings.wakeWordEnabled)
                updateNotification(controller.liveState.value)
            }
        }
    }

    private fun setupOverlayIfPermitted() {
        if (!Settings.canDrawOverlays(this)) {
            removeOverlay()
            return
        }
        if (rootContainer != null) return

        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        // Expandable dark glass status card
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(18).toFloat()
                setColor(Color.parseColor("#E6111526"))
                setStroke(dp(1), Color.parseColor("#6638BDF8"))
            }
            setPadding(dp(14), dp(10), dp(14), dp(10))
        }

        val title = TextView(this).apply {
            text = "Nova Ready"
            setTextColor(Color.parseColor("#F1F5F9"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(Typeface.DEFAULT_BOLD)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }

        val detail = TextView(this).apply {
            text = "Tap orb to speak over any app"
            setTextColor(Color.parseColor("#CBD5E1"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(2), 0, dp(6))
        }

        val confirmButtons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            setPadding(0, dp(2), 0, dp(4))
        }
        val yesBtn = buildPillButton("Yes", "#10B981", "#042F2E") {
            controller.respondToConfirmation(true)
        }
        val noBtn = buildPillButton("No", "#F87171", "#450A0A") {
            controller.respondToConfirmation(false)
        }
        confirmButtons.addView(yesBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = dp(6)
        })
        confirmButtons.addView(noBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val actions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val primaryBtn = buildPillButton("Speak", "#6366F1", "#FFFFFF") {
            val phase = controller.liveState.value.phase
            when (phase) {
                AgentPhase.THINKING, AgentPhase.EXECUTING, AgentPhase.AWAITING_CONFIRMATION ->
                    controller.cancelActiveTask()
                AgentPhase.SPEAKING -> controller.stopSpeaking()
                else -> controller.toggleListening(InputSource.OVERLAY)
            }
        }
        val chatBtn = buildPillButton("Chat", "#1E293B", "#38BDF8") {
            openMainApp()
            collapseCard()
        }
        val closeBtn = buildPillButton("✕", "#1E293B", "#94A3B8") {
            collapseCard()
        }
        actions.addView(primaryBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(6)
        })
        actions.addView(chatBtn, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(6)
        })
        actions.addView(closeBtn)

        card.addView(title)
        card.addView(detail)
        card.addView(confirmButtons)
        card.addView(actions)

        // Glowing floating Nova orb
        val orb = TextView(this).apply {
            text = "✦"
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            setTypeface(Typeface.DEFAULT_BOLD)
            elevation = dp(10).toFloat()
            background = buildOrbDrawable(AgentPhase.IDLE)
        }

        val cardParams = LinearLayout.LayoutParams(dp(230), LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        }
        container.addView(card, cardParams)
        container.addView(orb, LinearLayout.LayoutParams(dp(56), dp(56)))

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val metrics = resources.displayMetrics
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = dp(12)
            y = (metrics.heightPixels * 0.34f).toInt()
        }

        attachDragAndTapListener(orb, params)

        runCatching {
            windowManager?.addView(container, params)
            rootContainer = container
            orbView = orb
            statusCard = card
            titleText = title
            detailText = detail
            actionRow = actions
            confirmRow = confirmButtons
            primaryActionBtn = primaryBtn
            orbParams = params
        }
    }

    private fun attachDragAndTapListener(orb: View, params: WindowManager.LayoutParams) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var downTime = 0L

        orb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    downTime = System.currentTimeMillis()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (touchX - event.rawX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > dp(8) || abs(dy) > dp(8)) {
                        moved = true
                    }
                    if (moved) {
                        val metrics = resources.displayMetrics
                        params.x = (initialX + dx).coerceIn(0, metrics.widthPixels - dp(60))
                        params.y = (initialY + dy).coerceIn(dp(24), metrics.heightPixels - dp(96))
                        runCatching { windowManager?.updateViewLayout(rootContainer, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val elapsed = System.currentTimeMillis() - downTime
                    if (!moved) {
                        if (elapsed >= 500L) {
                            if (cardExpanded) collapseCard() else expandCard(autoCollapse = false)
                        } else {
                            handleOrbTap()
                        }
                    } else {
                        // Snap horizontally near edge
                        val metrics = resources.displayMetrics
                        val targetX = if (params.x > metrics.widthPixels / 2) {
                            metrics.widthPixels - dp(72)
                        } else {
                            dp(12)
                        }
                        params.x = targetX
                        runCatching { windowManager?.updateViewLayout(rootContainer, params) }
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun handleOrbTap() {
        val state = controller.liveState.value
        when (state.phase) {
            AgentPhase.THINKING, AgentPhase.EXECUTING -> {
                controller.cancelActiveTask()
                expandCard(autoCollapse = true)
            }
            AgentPhase.AWAITING_CONFIRMATION -> expandCard(autoCollapse = false)
            AgentPhase.SPEAKING -> {
                controller.stopSpeaking()
                controller.toggleListening(InputSource.OVERLAY)
                expandCard(autoCollapse = false)
            }
            else -> {
                controller.toggleListening(InputSource.OVERLAY)
                expandCard(autoCollapse = false)
            }
        }
    }

    private fun renderState(state: LiveAgentState) {
        val orb = orbView ?: return
        orb.background = buildOrbDrawable(state.phase)
        orb.text = when (state.phase) {
            AgentPhase.LISTENING -> "●"
            AgentPhase.THINKING -> "…"
            AgentPhase.EXECUTING -> if (state.currentStep > 0) "${state.currentStep}" else "⚡"
            AgentPhase.AWAITING_CONFIRMATION -> "!"
            AgentPhase.SPEAKING -> "♪"
            AgentPhase.WAKE_LISTENING -> "✦"
            AgentPhase.IDLE -> "✦"
        }

        titleText?.text = state.headline
        detailText?.text = state.detail.ifBlank {
            when (state.phase) {
                AgentPhase.WAKE_LISTENING -> "Listening for \"Hey Nova\""
                AgentPhase.LISTENING -> "Speak your command…"
                else -> "Tap orb to talk over any app"
            }
        }

        val showConfirm = state.phase == AgentPhase.AWAITING_CONFIRMATION && state.pendingConfirmation != null
        confirmRow?.visibility = if (showConfirm) View.VISIBLE else View.GONE

        primaryActionBtn?.apply {
            when (state.phase) {
                AgentPhase.THINKING, AgentPhase.EXECUTING, AgentPhase.AWAITING_CONFIRMATION -> {
                    text = "Stop"
                    background = roundedRect("#EF4444", dp(12))
                }
                AgentPhase.LISTENING -> {
                    text = "Stop Mic"
                    background = roundedRect("#F43F5E", dp(12))
                }
                AgentPhase.SPEAKING -> {
                    text = "Mute"
                    background = roundedRect("#0EA5E9", dp(12))
                }
                else -> {
                    text = "Speak"
                    background = roundedRect("#6366F1", dp(12))
                }
            }
        }

        when (state.phase) {
            AgentPhase.LISTENING,
            AgentPhase.THINKING,
            AgentPhase.EXECUTING,
            AgentPhase.AWAITING_CONFIRMATION,
            AgentPhase.SPEAKING -> expandCard(autoCollapse = false)
            AgentPhase.IDLE, AgentPhase.WAKE_LISTENING -> {
                if (cardExpanded) {
                    scheduleAutoCollapse(4200L)
                }
            }
        }
    }

    private fun expandCard(autoCollapse: Boolean) {
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        cardExpanded = true
        statusCard?.visibility = View.VISIBLE
        if (autoCollapse) {
            scheduleAutoCollapse(4200L)
        }
    }

    private fun collapseCard() {
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        cardExpanded = false
        statusCard?.visibility = View.GONE
    }

    private fun scheduleAutoCollapse(delayMs: Long) {
        collapseRunnable?.let { mainHandler.removeCallbacks(it) }
        val r = Runnable {
            val phase = controller.liveState.value.phase
            if (phase == AgentPhase.IDLE || phase == AgentPhase.WAKE_LISTENING) {
                collapseCard()
            }
        }
        collapseRunnable = r
        mainHandler.postDelayed(r, delayMs)
    }

    private fun removeOverlay() {
        rootContainer?.let { view ->
            runCatching { windowManager?.removeView(view) }
        }
        rootContainer = null
        orbView = null
        statusCard = null
        titleText = null
        detailText = null
        actionRow = null
        confirmRow = null
        primaryActionBtn = null
        orbParams = null
    }

    private fun buildOrbDrawable(phase: AgentPhase): GradientDrawable {
        val colors = when (phase) {
            AgentPhase.LISTENING -> intArrayOf(Color.parseColor("#F43F5E"), Color.parseColor("#A855F7"))
            AgentPhase.THINKING, AgentPhase.EXECUTING -> intArrayOf(Color.parseColor("#F59E0B"), Color.parseColor("#6366F1"))
            AgentPhase.AWAITING_CONFIRMATION -> intArrayOf(Color.parseColor("#F97316"), Color.parseColor("#EF4444"))
            AgentPhase.SPEAKING -> intArrayOf(Color.parseColor("#06B6D4"), Color.parseColor("#3B82F6"))
            AgentPhase.WAKE_LISTENING -> intArrayOf(Color.parseColor("#10B981"), Color.parseColor("#06B6D4"))
            AgentPhase.IDLE -> intArrayOf(Color.parseColor("#6366F1"), Color.parseColor("#38BDF8"))
        }
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(2), Color.parseColor("#AAFFFFFF"))
        }
    }

    private fun buildPillButton(
        label: String,
        bgHex: String,
        fgHex: String,
        onClick: () -> Unit
    ): TextView {
        return TextView(this).apply {
            text = label
            gravity = Gravity.CENTER
            setTextColor(Color.parseColor(fgHex))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            background = roundedRect(bgHex, dp(12))
            setPadding(dp(10), dp(6), dp(10), dp(6))
            setOnClickListener { onClick() }
        }
    }

    private fun roundedRect(hex: String, radiusPx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx.toFloat()
            setColor(Color.parseColor(hex))
        }

    private fun openMainApp() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.overlay_channel_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.overlay_channel_description)
                setShowBadge(false)
            }
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(state: LiveAgentState) {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIFICATION_ID, buildNotification(state))
    }

    private fun buildNotification(state: LiveAgentState): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val speakPending = servicePendingIntent(11, ACTION_SPEAK)
        val stopTaskPending = servicePendingIntent(12, ACTION_STOP_TASK)
        val wakePending = servicePendingIntent(13, ACTION_TOGGLE_WAKE)
        val closePending = servicePendingIntent(14, ACTION_STOP_SERVICE)

        val isRunningTask = state.phase == AgentPhase.THINKING ||
            state.phase == AgentPhase.EXECUTING ||
            state.phase == AgentPhase.AWAITING_CONFIRMATION
        val wakeOn = controller.settings.value.wakeWordEnabled

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Nova Agent · ${state.headline}")
            .setContentText(
                state.detail.ifBlank {
                    if (wakeOn) "Background wake ON — say \"Hey Nova\""
                    else "Tap Speak or the floating orb from any app"
                }
            )
            .setContentIntent(openPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, if (isRunningTask) "Stop" else "Speak", if (isRunningTask) stopTaskPending else speakPending)
            .addAction(0, if (wakeOn) "Wake: ON" else "Wake: OFF", wakePending)
            .addAction(0, "Close", closePending)

        return builder.build()
    }

    private fun servicePendingIntent(requestCode: Int, action: String): PendingIntent {
        val intent = Intent(this, NovaOverlayService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()

    companion object {
        private const val CHANNEL_ID = "nova_overlay_channel"
        private const val NOTIFICATION_ID = 4011

        const val ACTION_SPEAK = "com.nova.agent.ACTION_SPEAK"
        const val ACTION_STOP_TASK = "com.nova.agent.ACTION_STOP_TASK"
        const val ACTION_TOGGLE_WAKE = "com.nova.agent.ACTION_TOGGLE_WAKE"
        const val ACTION_STOP_SERVICE = "com.nova.agent.ACTION_STOP_SERVICE"
        const val ACTION_REFRESH_OVERLAY = "com.nova.agent.ACTION_REFRESH_OVERLAY"

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context, action: String? = null) {
            val intent = Intent(context, NovaOverlayService::class.java).apply {
                if (action != null) this.action = action
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NovaOverlayService::class.java))
        }
    }
}
