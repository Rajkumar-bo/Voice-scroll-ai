package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.net.Uri
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.example.data.AppStateRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private const val TAG = "FloatingHudService"
private const val NOTIFICATION_CHANNEL_ID = "floating_hud_service_channel"
private const val NOTIFICATION_ID = 2402

/**
 * High-performance Android Floating Overlay Service rendering a 3D Holographic HUD
 * with live agent thought bubbles and an emergency pause/resume trigger floating
 * over any third-party app.
 */
class FloatingHolographicHudService : Service() {

    private var windowManager: WindowManager? = null
    private var hudView: FloatingHudView? = null
    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(NOTIFICATION_ID, buildForegroundNotification())
        AppStateRegistry.setFloatingHudActive(true)

        if (!canDrawOverlays(this)) {
            Log.w(TAG, "Cannot draw overlays: Permission missing.")
            stopSelf()
            return
        }

        windowManager = getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        initOverlayView()
    }

    private fun initOverlayView() {
        val wm = windowManager ?: return

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val density = resources.displayMetrics.density
        val initialWidth = (290 * density).toInt()
        val initialHeight = (120 * density).toInt()

        val params = WindowManager.LayoutParams(
            initialWidth,
            initialHeight,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (20 * density).toInt()
            y = (100 * density).toInt()
        }

        val view = FloatingHudView(this, params, wm) {
            val paused = AppStateRegistry.toggleAutomationPaused()
            AppStateRegistry.setHudThought(if (paused) "Automation PAUSED by User" else "Automation Resumed")
        }

        hudView = view
        try {
            wm.addView(view, params)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to add floating HUD to window manager", e)
            stopSelf()
        }

        // Live observation of thought and telemetry
        serviceScope.launch {
            while (true) {
                view.invalidate()
                delay(33L) // ~30 fps smooth 3D HUD animation
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        serviceScope.cancel()
        AppStateRegistry.setFloatingHudActive(false)
        hudView?.let {
            runCatching { windowManager?.removeView(it) }
        }
        hudView = null
    }

    private fun buildForegroundNotification(): Notification {
        val channelName = "Floating 3D Holographic HUD"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(NOTIFICATION_CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    NOTIFICATION_CHANNEL_ID,
                    channelName,
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Displays the floating 3D holographic agent HUD over active apps."
                }
                manager.createNotificationChannel(channel)
            }
        }

        val launchIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        return NotificationCompat.Builder(this, NOTIFICATION_CHANNEL_ID)
            .setContentTitle("Floating 3D Holographic HUD Active")
            .setContentText("Tap to return to Remote MCP control dashboard.")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(launchIntent)
            .setOngoing(true)
            .build()
    }

    companion object {
        fun canDrawOverlays(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                Settings.canDrawOverlays(context)
            } else {
                true
            }
        }

        fun requestOverlayPermission(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(context)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        }

        fun start(context: Context) {
            if (!canDrawOverlays(context)) {
                requestOverlayPermission(context)
                return
            }
            val intent = Intent(context, FloatingHolographicHudService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingHolographicHudService::class.java))
        }
    }
}

/**
 * Custom 3D Holographic HUD Canvas View rendered directly onto Android WindowManager.
 */
private class FloatingHudView(
    context: Context,
    private val layoutParams: WindowManager.LayoutParams,
    private val windowManager: WindowManager,
    private val onTogglePause: () -> Unit
) : View(context) {

    private var initialX = 0
    private var initialY = 0
    private var initialTouchX = 0f
    private var initialTouchY = 0f
    private var isDragging = false
    private var animPhase = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#EE0B1329")
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#4438BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }

    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        textSize = 13f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
    }

    private val thoughtPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 12f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
    }

    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#94A3B8")
        textSize = 10f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.NORMAL)
    }

    private val buttonBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val buttonTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 11f * resources.displayMetrics.scaledDensity
        typeface = android.graphics.Typeface.create(android.graphics.Typeface.MONOSPACE, android.graphics.Typeface.BOLD)
        textAlign = Paint.Align.CENTER
    }

    private val pauseBtnRect = RectF()
    private val closeBtnRect = RectF()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.action) {
            MotionEvent.ACTION_DOWN -> {
                initialX = layoutParams.x
                initialY = layoutParams.y
                initialTouchX = event.rawX
                initialTouchY = event.rawY
                isDragging = false

                // Check button taps
                val localX = event.x
                val localY = event.y
                if (pauseBtnRect.contains(localX, localY)) {
                    onTogglePause()
                    invalidate()
                    return true
                }
                if (closeBtnRect.contains(localX, localY)) {
                    FloatingHolographicHudService.stop(context)
                    return true
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = (event.rawX - initialTouchX).toInt()
                val dy = (event.rawY - initialTouchY).toInt()
                if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                    isDragging = true
                }
                if (isDragging) {
                    layoutParams.x = initialX + dx
                    layoutParams.y = initialY + dy
                    windowManager.updateViewLayout(this, layoutParams)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        animPhase = (animPhase + 0.05f) % (2 * PI.toFloat())

        val w = width.toFloat()
        val h = height.toFloat()
        val density = resources.displayMetrics.density

        // 1. Draw Glassmorphism Chassis
        val cardRect = RectF(4f, 4f, w - 4f, h - 4f)
        canvas.drawRoundRect(cardRect, 18f * density, 18f * density, bgPaint)

        // Pulsing Holographic Border
        val glowAlpha = (140 + (50 * sin(animPhase))).toInt().coerceIn(0, 255)
        borderPaint.color = Color.argb(glowAlpha, 56, 189, 248)
        canvas.drawRoundRect(cardRect, 18f * density, 18f * density, borderPaint)

        // 2. Draw 3D Floating Mini Wireframe Beacon in top-left
        val beaconCx = 26f * density
        val beaconCy = 28f * density
        val orbitR = 12f * density
        val rotX = beaconCx + orbitR * cos(animPhase)
        val rotY = beaconCy + (orbitR * 0.45f) * sin(animPhase)

        val beaconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
        canvas.drawCircle(beaconCx, beaconCy, orbitR, beaconPaint)
        canvas.drawCircle(rotX, rotY, 3.5f * density, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        })

        // 3. Header Text
        val isPaused = AppStateRegistry.isAutomationPaused.value
        val titleText = if (isPaused) "⏸ AUTOMATION PAUSED" else "🧠 MCP AGENT THOUGHT"
        titlePaint.color = if (isPaused) Color.parseColor("#F59E0B") else Color.parseColor("#38BDF8")
        canvas.drawText(titleText, 46f * density, 24f * density, titlePaint)

        // 4. Live Thought / Last Gesture
        val thought = AppStateRegistry.activeHudThought.value
            ?: AppStateRegistry.accessibilityTelemetry.value.lastGestureLabel.takeIf { it.isNotBlank() }
            ?: "Standby • Monitoring automation stream"
        val displayThought = if (thought.length > 32) thought.take(30) + "…" else thought
        canvas.drawText(displayThought, 46f * density, 42f * density, thoughtPaint)

        // Telemetry subtext
        val tel = AppStateRegistry.accessibilityTelemetry.value
        val sub = "Dispatched: ${tel.gesturesDispatched} | Win: ${tel.interactiveWindowCount}"
        canvas.drawText(sub, 46f * density, 58f * density, subPaint)

        // 5. Interactive Pause/Resume Button
        val btnW = 90f * density
        val btnH = 32f * density
        val btnLeft = 14f * density
        val btnTop = h - btnH - 12f * density
        pauseBtnRect.set(btnLeft, btnTop, btnLeft + btnW, btnTop + btnH)

        buttonBgPaint.color = if (isPaused) Color.parseColor("#059669") else Color.parseColor("#D97706")
        canvas.drawRoundRect(pauseBtnRect, 10f * density, 10f * density, buttonBgPaint)
        val btnText = if (isPaused) "▶ Resume" else "⏸ Pause"
        canvas.drawText(btnText, pauseBtnRect.centerX(), pauseBtnRect.centerY() + 4f * density, buttonTextPaint)

        // 6. Close / Minimize Button
        val closeBtnW = 60f * density
        val closeBtnLeft = pauseBtnRect.right + 10f * density
        closeBtnRect.set(closeBtnLeft, btnTop, closeBtnLeft + closeBtnW, btnTop + btnH)
        buttonBgPaint.color = Color.parseColor("#334155")
        canvas.drawRoundRect(closeBtnRect, 10f * density, 10f * density, buttonBgPaint)
        canvas.drawText("Hide", closeBtnRect.centerX(), closeBtnRect.centerY() + 4f * density, buttonTextPaint)
    }
}
