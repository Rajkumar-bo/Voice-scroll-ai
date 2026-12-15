package com.example.service

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.example.data.AppStateRegistry

/**
 * Manages the system-wide visual gesture overlay view attached to WindowManager
 * using TYPE_ACCESSIBILITY_OVERLAY. This ensures taps, slides, scrolls, and back actions
 * performed by AI models (Claude, ChatGPT, Gemini) are visibly projected directly onto
 * the user's phone screen over any application.
 */
object SystemGestureOverlayManager {

    private const val TAG = "SystemGestureOverlay"
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var windowManager: WindowManager? = null

    @Volatile
    private var overlayView: SystemGestureOverlayView? = null

    @Volatile
    private var isAttached: Boolean = false

    fun attach(service: RemoteControlAccessibilityService) {
        mainHandler.post {
            try {
                if (isAttached && overlayView != null) return@post
                val wm = service.getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return@post
                windowManager = wm

                val view = SystemGestureOverlayView(service).apply {
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                    isClickable = false
                    isFocusable = false
                }
                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.MATCH_PARENT,
                    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    gravity = Gravity.TOP or Gravity.START
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }

                wm.addView(view, params)
                overlayView = view
                isAttached = true
                Log.i(TAG, "SystemGestureOverlay attached successfully via TYPE_ACCESSIBILITY_OVERLAY")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to attach SystemGestureOverlay window", e)
            }
        }
    }

    fun detach() {
        mainHandler.post {
            try {
                if (isAttached && overlayView != null) {
                    windowManager?.removeViewImmediate(overlayView)
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to detach SystemGestureOverlay window", e)
            } finally {
                overlayView = null
                windowManager = null
                isAttached = false
            }
        }
    }

    fun postGesture(event: GestureVisualEvent) {
        if (!AppStateRegistry.config.value.screenGestureOverlayEnabled) return
        mainHandler.post {
            overlayView?.addGesture(event)
        }
    }

    fun postNavigationBadge(title: String, type: GestureVisualType = GestureVisualType.BACK) {
        if (!AppStateRegistry.config.value.screenGestureOverlayEnabled) return
        mainHandler.post {
            overlayView?.showSystemNavBadge(title, type)
        }
    }

    fun completeGesture(id: String, success: Boolean) {
        mainHandler.post {
            overlayView?.completeGesture(id, success)
        }
    }
}
