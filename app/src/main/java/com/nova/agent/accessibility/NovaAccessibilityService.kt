package com.nova.agent.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import com.nova.agent.data.ActionExecutionResult
import com.nova.agent.data.ScreenElement
import com.nova.agent.data.ScreenSnapshot
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs

class NovaAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastElements: List<ScreenElement> = emptyList()

    @Volatile
    private var lastSnapshotPackage: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceRef = WeakReference(this)
        _isConnected.value = true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotBlank() && pkg != packageName && pkg != "com.android.systemui") {
            _currentPackage.value = pkg
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        if (serviceRef?.get() === this) {
            serviceRef = null
            _isConnected.value = false
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (serviceRef?.get() === this) {
            serviceRef = null
            _isConnected.value = false
        }
        super.onDestroy()
    }

    suspend fun captureSnapshot(includeScreenshot: Boolean = false): ScreenSnapshot? {
        val root = getTargetRootNode() ?: return null
        val pkg = root.packageName?.toString().orEmpty().ifBlank { _currentPackage.value }
        val appLabel = resolveAppLabel(pkg)
        val metrics = resources.displayMetrics
        val screenshotB64 = if (includeScreenshot) takeScreenshotBase64() else null

        val snapshot = ScreenSnapshotBuilder.build(
            root = root,
            packageName = pkg,
            appLabel = appLabel,
            screenWidth = metrics.widthPixels,
            screenHeight = metrics.heightPixels,
            screenshotBase64 = screenshotB64
        )
        lastElements = snapshot.elements
        lastSnapshotPackage = pkg
        return snapshot
    }

    fun getLastElements(): List<ScreenElement> = lastElements

    suspend fun describeScreenBrief(): ActionExecutionResult {
        val snap = captureSnapshot(includeScreenshot = false)
            ?: return ActionExecutionResult(
                success = false,
                badgeLabel = "Screen unreadable",
                summary = "Screen control could not read the current app window."
            )

        val readableTexts = snap.elements
            .map { it.displayLabel.trim() }
            .filter { it.length >= 2 }
            .distinct()
            .take(12)

        val summary = if (readableTexts.isEmpty()) {
            "Currently showing ${snap.appLabel}, but there is no readable text on screen."
        } else {
            "On ${snap.appLabel}, I can see: ${readableTexts.joinToString(", ")}."
        }
        return ActionExecutionResult(true, "Read ${snap.appLabel}", summary)
    }

    suspend fun clickElement(elementId: Int): ActionExecutionResult {
        val target = lastElements.firstOrNull { it.id == elementId }
            ?: run {
                captureSnapshot(includeScreenshot = false)
                lastElements.firstOrNull { it.id == elementId }
            }
            ?: return ActionExecutionResult(
                false,
                "Element [$elementId] missing",
                "Could not find element [$elementId] on the current screen. Call read_screen first to refresh IDs."
            )

        val node = findLiveNode(target)
        if (node != null) {
            var clickable: AccessibilityNodeInfo? = node
            var depth = 0
            while (clickable != null && depth < 5) {
                if (clickable.isClickable && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return ActionExecutionResult(
                        true,
                        "Tapped ${shortName(target)}",
                        "Tapped [${target.id}] \"${target.displayLabel.ifBlank { target.className }}\".",
                        waitAfterMs = 950L
                    )
                }
                val currentNode = clickable
                clickable = runCatching { currentNode.parent }.getOrNull()
                depth++
            }
        }

        // Reliable gesture fallback for Compose/Flutter/WebView/custom elements
        val tapped = dispatchTap(target.centerX.toFloat(), target.centerY.toFloat(), durationMs = 70L)
        return if (tapped) {
            ActionExecutionResult(
                true,
                "Tapped ${shortName(target)}",
                "Gesture-tapped [${target.id}] \"${target.displayLabel.ifBlank { target.className }}\" at (${target.centerX}, ${target.centerY}).",
                waitAfterMs = 950L
            )
        } else {
            ActionExecutionResult(
                false,
                "Tap failed",
                "Could not tap element [${target.id}] \"${target.displayLabel}\"."
            )
        }
    }

    suspend fun clickByText(query: String): ActionExecutionResult {
        val clean = query.trim()
        if (clean.isEmpty()) {
            return ActionExecutionResult(false, "No target text", "Please specify what button or item to tap.")
        }
        val snap = captureSnapshot(includeScreenshot = false)
            ?: return ActionExecutionResult(false, "Screen unavailable", "Could not inspect the current screen.")

        val lower = clean.lowercase(Locale.getDefault())
        val exact = snap.elements.firstOrNull {
            it.text.equals(clean, true) || it.contentDesc.equals(clean, true)
        }
        val partial = exact ?: snap.elements.firstOrNull {
            it.isClickable && (it.text.lowercase(Locale.getDefault()).contains(lower) ||
                it.contentDesc.lowercase(Locale.getDefault()).contains(lower))
        } ?: snap.elements.firstOrNull {
            it.text.lowercase(Locale.getDefault()).contains(lower) ||
                it.contentDesc.lowercase(Locale.getDefault()).contains(lower) ||
                it.resourceId.lowercase(Locale.getDefault()).contains(lower)
        }

        return if (partial != null) {
            clickElement(partial.id)
        } else {
            ActionExecutionResult(
                false,
                "Not found: $clean",
                "Could not find \"$clean\" on ${snap.appLabel}."
            )
        }
    }

    suspend fun longPressElement(elementId: Int): ActionExecutionResult {
        val target = lastElements.firstOrNull { it.id == elementId }
            ?: return ActionExecutionResult(false, "Element missing", "Element [$elementId] not found on screen.")

        val node = findLiveNode(target)
        if (node != null && node.isLongClickable &&
            node.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)
        ) {
            return ActionExecutionResult(
                true,
                "Long-pressed ${shortName(target)}",
                "Long-pressed [${target.id}] \"${target.displayLabel}\".",
                waitAfterMs = 800L
            )
        }
        val ok = dispatchTap(target.centerX.toFloat(), target.centerY.toFloat(), durationMs = 650L)
        return if (ok) {
            ActionExecutionResult(
                true,
                "Long-pressed ${shortName(target)}",
                "Gesture long-pressed [${target.id}] at (${target.centerX}, ${target.centerY}).",
                waitAfterMs = 800L
            )
        } else {
            ActionExecutionResult(false, "Long-press failed", "Could not long-press [${target.id}].")
        }
    }

    suspend fun typeText(
        elementId: Int,
        text: String,
        pressEnter: Boolean = false,
        clearFirst: Boolean = true
    ): ActionExecutionResult {
        var targetNode: AccessibilityNodeInfo? = null
        var targetElement: ScreenElement? = null

        if (elementId > 0) {
            targetElement = lastElements.firstOrNull { it.id == elementId }
                ?: run {
                    captureSnapshot(includeScreenshot = false)
                    lastElements.firstOrNull { it.id == elementId }
                }
            if (targetElement != null) {
                targetNode = findLiveNode(targetElement)
                if (targetNode != null && !targetNode.isEditable) {
                    // Try clicking to expand/focus a fake search bar first
                    targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    dispatchTap(targetElement.centerX.toFloat(), targetElement.centerY.toFloat(), 60L)
                }
            }
        }

        if (targetNode == null || !targetNode.isEditable) {
            val root = getTargetRootNode()
            targetNode = root?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                ?: root?.let { findFirstEditable(it) }
        }

        if (targetNode == null) {
            return ActionExecutionResult(
                false,
                "No text box found",
                "Could not find an editable input field on screen. Tap the search/message box first, then type."
            )
        }

        targetNode.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        targetNode.performAction(AccessibilityNodeInfo.ACTION_FOCUS)

        val finalText = if (clearFirst) {
            text
        } else {
            val existing = targetNode.text?.toString().orEmpty()
            existing + text
        }

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, finalText)
        }
        val typed = targetNode.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)

        var enterResult = ""
        if (typed && pressEnter) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val entered = targetNode.performAction(
                    AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
                )
                enterResult = if (entered) " and submitted (Enter)." else " (Enter wasn't supported; click Search/Send button)."
            } else {
                enterResult = " (Now click the Search or Send button on screen.)"
            }
        }

        return if (typed) {
            ActionExecutionResult(
                true,
                "Typed \"${text.take(18)}\"",
                "Typed \"$text\" into input field$enterResult",
                waitAfterMs = if (pressEnter) 1100L else 550L
            )
        } else {
            ActionExecutionResult(
                false,
                "Type failed",
                "Could not type into that field. Try tapping it first or using another element ID."
            )
        }
    }

    suspend fun pressEnter(): ActionExecutionResult {
        val root = getTargetRootNode()
            ?: return ActionExecutionResult(false, "Screen unavailable", "Could not access active window.")
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: findFirstEditable(root)
        if (focused != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val ok = focused.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            if (ok) {
                return ActionExecutionResult(true, "Pressed Enter", "Submitted the active text field.", waitAfterMs = 1000L)
            }
        }
        return ActionExecutionResult(
            false,
            "Enter unavailable",
            "Could not trigger IME Enter. Tap the Search/Send button directly using click_element."
        )
    }

    suspend fun tapCoordinates(x: Int, y: Int): ActionExecutionResult {
        val metrics = resources.displayMetrics
        val cx = x.coerceIn(1, metrics.widthPixels - 1).toFloat()
        val cy = y.coerceIn(1, metrics.heightPixels - 1).toFloat()
        val ok = dispatchTap(cx, cy, 70L)
        return if (ok) {
            ActionExecutionResult(true, "Tapped ($x,$y)", "Tapped screen at ($x, $y).", waitAfterMs = 950L)
        } else {
            ActionExecutionResult(false, "Tap failed", "Gesture tap at ($x, $y) failed.")
        }
    }

    suspend fun scroll(direction: String): ActionExecutionResult {
        val metrics = resources.displayMetrics
        val w = metrics.widthPixels.toFloat()
        val h = metrics.heightPixels.toFloat()
        val dir = direction.trim().lowercase(Locale.getDefault())

        val ok = when (dir) {
            "down", "forward", "neeche" ->
                dispatchSwipe(w * 0.5f, h * 0.76f, w * 0.5f, h * 0.26f, 360L)
            "up", "backward", "back_scroll", "upar" ->
                dispatchSwipe(w * 0.5f, h * 0.28f, w * 0.5f, h * 0.78f, 360L)
            "left", "baaye" ->
                dispatchSwipe(w * 0.82f, h * 0.5f, w * 0.18f, h * 0.5f, 320L)
            "right", "daaye" ->
                dispatchSwipe(w * 0.18f, h * 0.5f, w * 0.82f, h * 0.5f, 320L)
            else -> dispatchSwipe(w * 0.5f, h * 0.76f, w * 0.5f, h * 0.26f, 360L)
        }

        return if (ok) {
            ActionExecutionResult(true, "Scrolled $dir", "Scrolled $dir on the current screen.", waitAfterMs = 850L)
        } else {
            ActionExecutionResult(false, "Scroll failed", "Could not scroll $dir.")
        }
    }

    suspend fun swipe(startX: Int, startY: Int, endX: Int, endY: Int, durationMs: Long): ActionExecutionResult {
        val metrics = resources.displayMetrics
        val sx = startX.coerceIn(1, metrics.widthPixels - 1).toFloat()
        val sy = startY.coerceIn(1, metrics.heightPixels - 1).toFloat()
        val ex = endX.coerceIn(1, metrics.widthPixels - 1).toFloat()
        val ey = endY.coerceIn(1, metrics.heightPixels - 1).toFloat()
        val dur = durationMs.coerceIn(100L, 2000L)
        val ok = dispatchSwipe(sx, sy, ex, ey, dur)
        return if (ok) {
            ActionExecutionResult(true, "Swiped screen", "Swiped from ($startX,$startY) to ($endX,$endY).", waitAfterMs = 850L)
        } else {
            ActionExecutionResult(false, "Swipe failed", "Swipe gesture failed.")
        }
    }

    fun goBack(): ActionExecutionResult {
        val ok = performGlobalAction(GLOBAL_ACTION_BACK)
        return ActionExecutionResult(ok, if (ok) "Pressed Back" else "Back failed", if (ok) "Navigated back." else "Back action failed.", waitAfterMs = 700L)
    }

    fun goHome(): ActionExecutionResult {
        val ok = performGlobalAction(GLOBAL_ACTION_HOME)
        return ActionExecutionResult(ok, if (ok) "Went Home" else "Home failed", if (ok) "Returned to the Home screen." else "Home action failed.", waitAfterMs = 900L)
    }

    fun openRecents(): ActionExecutionResult {
        val ok = performGlobalAction(GLOBAL_ACTION_RECENTS)
        return ActionExecutionResult(ok, if (ok) "Opened Recents" else "Recents failed", if (ok) "Opened recent apps." else "Recents action failed.", waitAfterMs = 700L)
    }

    fun openNotifications(): ActionExecutionResult {
        val ok = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        return ActionExecutionResult(ok, if (ok) "Opened Notifications" else "Notifications failed", if (ok) "Pulled down the notification shade." else "Could not open notifications.", waitAfterMs = 700L)
    }

    private fun getTargetRootNode(): AccessibilityNodeInfo? {
        // Prefer the top non-Nova application window so our own floating bubble doesn't hide the app UI
        val winList = runCatching { windows }.getOrNull().orEmpty()
        val appWindow = winList
            .filter { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.root != null }
            .firstOrNull { win ->
                val pkg = win.root?.packageName?.toString().orEmpty()
                pkg.isNotBlank() && pkg != packageName
            }
        if (appWindow?.root != null) {
            return appWindow.root
        }

        val fallback = rootInActiveWindow
        if (fallback != null && fallback.packageName?.toString() != packageName) {
            return fallback
        }
        return fallback
    }

    private fun resolveAppLabel(pkg: String): String {
        if (pkg.isBlank()) return "Screen"
        return runCatching {
            val ai = packageManager.getApplicationInfo(pkg, 0)
            packageManager.getApplicationLabel(ai).toString()
        }.getOrElse { pkg.substringAfterLast('.') }
    }

    private fun findLiveNode(target: ScreenElement): AccessibilityNodeInfo? {
        val root = getTargetRootNode() ?: return null
        var best: AccessibilityNodeInfo? = null
        var bestScore = -1
        val rect = Rect()

        fun scan(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 28) return
            if (node.isVisibleToUser) {
                node.getBoundsInScreen(rect)
                val cx = (rect.left + rect.right) / 2
                val cy = (rect.top + rect.bottom) / 2
                val dist = abs(cx - target.centerX) + abs(cy - target.centerY)
                val text = node.text?.toString()?.trim().orEmpty()
                val desc = node.contentDescription?.toString()?.trim().orEmpty()
                val resId = node.viewIdResourceName?.trim().orEmpty()

                var score = 0
                if (resId.isNotEmpty() && resId == target.resourceId) score += 50
                if (text.isNotEmpty() && text == target.text) score += 45
                if (desc.isNotEmpty() && desc == target.contentDesc) score += 40
                if (dist <= 20) score += 35
                else if (dist <= 60) score += 15
                if (node.isClickable == target.isClickable) score += 8
                if (node.isEditable == target.isEditable) score += 8

                if (score > bestScore && score >= 40) {
                    bestScore = score
                    best = node
                }
            }
            for (i in 0 until node.childCount) {
                val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
                scan(child, depth + 1)
            }
        }

        scan(root, 0)
        return best
    }

    private fun findFirstEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (root.isVisibleToUser && root.isEditable) return root
        for (i in 0 until root.childCount) {
            val child = runCatching { root.getChild(i) }.getOrNull() ?: continue
            val found = findFirstEditable(child)
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchTap(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceAtLeast(40L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchSwipe(
        startX: Float,
        startY: Float,
        endX: Float,
        endY: Float,
        durationMs: Long
    ): Boolean {
        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(100L, 2000L))
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGestureAwait(gesture)
    }

    private suspend fun dispatchGestureAwait(gesture: GestureDescription): Boolean =
        suspendCancellableCoroutine { cont ->
            val ok = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null
            )
            if (!ok && cont.isActive) {
                cont.resume(false)
            }
        }

    private suspend fun takeScreenshotBase64(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val encoded = runCatching {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                                screenshot.hardwareBuffer.close()
                                if (hwBitmap == null) return@runCatching null
                                val soft = hwBitmap.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap.recycle()
                                val maxWidth = 720
                                val scaled = if (soft.width > maxWidth) {
                                    val ratio = maxWidth.toFloat() / soft.width.toFloat()
                                    val targetH = (soft.height * ratio).toInt().coerceAtLeast(1)
                                    val b = Bitmap.createScaledBitmap(soft, maxWidth, targetH, true)
                                    soft.recycle()
                                    b
                                } else {
                                    soft
                                }
                                val out = ByteArrayOutputStream()
                                scaled.compress(Bitmap.CompressFormat.JPEG, 58, out)
                                scaled.recycle()
                                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
                            }.getOrNull()
                            if (cont.isActive) cont.resume(encoded)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun shortName(el: ScreenElement): String {
        val raw = el.displayLabel.ifBlank { el.className.ifBlank { "item" } }
        return if (raw.length > 22) raw.take(20) + "…" else raw
    }

    companion object {
        @Volatile
        private var serviceRef: WeakReference<NovaAccessibilityService>? = null

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _currentPackage = MutableStateFlow("")
        val currentPackage: StateFlow<String> = _currentPackage.asStateFlow()

        fun getInstance(): NovaAccessibilityService? = serviceRef?.get()
    }
}
