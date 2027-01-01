package com.nova.agent.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.nova.agent.data.ScreenElement
import com.nova.agent.data.ScreenSnapshot

object ScreenSnapshotBuilder {

    private const val MAX_ELEMENTS = 90
    private const val MAX_DEPTH = 28

    fun build(
        root: AccessibilityNodeInfo,
        packageName: String,
        appLabel: String,
        screenWidth: Int,
        screenHeight: Int,
        screenshotBase64: String? = null
    ): ScreenSnapshot {
        val elements = mutableListOf<ScreenElement>()
        val seenKeys = HashSet<String>()

        traverse(
            node = root,
            depth = 0,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            out = elements,
            seenKeys = seenKeys
        )

        val compact = formatCompact(appLabel, packageName, screenWidth, screenHeight, elements)
        return ScreenSnapshot(
            packageName = packageName,
            appLabel = appLabel,
            screenWidth = screenWidth,
            screenHeight = screenHeight,
            elements = elements,
            compactDescription = compact,
            screenshotBase64 = screenshotBase64
        )
    }

    private fun traverse(
        node: AccessibilityNodeInfo?,
        depth: Int,
        screenWidth: Int,
        screenHeight: Int,
        out: MutableList<ScreenElement>,
        seenKeys: MutableSet<String>
    ) {
        if (node == null || depth > MAX_DEPTH || out.size >= MAX_ELEMENTS) return
        if (!node.isVisibleToUser) return

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val onScreen = rect.right > 0 && rect.bottom > 0 &&
            rect.left < screenWidth && rect.top < screenHeight &&
            rect.width() > 6 && rect.height() > 6

        val text = node.text?.toString()?.trim().orEmpty().take(160)
        val desc = node.contentDescription?.toString()?.trim().orEmpty().take(160)
        val resId = node.viewIdResourceName?.trim().orEmpty()
        val shortClass = node.className?.toString()?.substringAfterLast('.').orEmpty()

        val isInteresting = node.isClickable ||
            node.isEditable ||
            node.isScrollable ||
            node.isCheckable ||
            node.isFocused ||
            text.isNotEmpty() ||
            desc.isNotEmpty()

        if (onScreen && isInteresting) {
            val labelKey = "$text|$desc|$resId|${rect.left / 12}|${rect.top / 12}"
            val meaningfulText = text.isNotEmpty() || desc.isNotEmpty() || node.isEditable ||
                node.isScrollable || (node.isClickable && resId.isNotEmpty())
            if (meaningfulText && seenKeys.add(labelKey)) {
                out.add(
                    ScreenElement(
                        id = out.size + 1,
                        text = text,
                        contentDesc = desc,
                        resourceId = resId,
                        className = shortClass,
                        left = rect.left.coerceAtLeast(0),
                        top = rect.top.coerceAtLeast(0),
                        right = rect.right.coerceAtMost(screenWidth),
                        bottom = rect.bottom.coerceAtMost(screenHeight),
                        isClickable = node.isClickable,
                        isEditable = node.isEditable,
                        isScrollable = node.isScrollable,
                        isCheckable = node.isCheckable,
                        isChecked = node.isChecked,
                        isFocused = node.isFocused
                    )
                )
            }
        }

        val count = node.childCount
        for (i in 0 until count) {
            if (out.size >= MAX_ELEMENTS) break
            val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
            traverse(child, depth + 1, screenWidth, screenHeight, out, seenKeys)
        }
    }

    private fun formatCompact(
        appLabel: String,
        packageName: String,
        width: Int,
        height: Int,
        elements: List<ScreenElement>
    ): String {
        val sb = StringBuilder()
        sb.append("Active App: ").append(appLabel.ifBlank { packageName })
            .append(" (").append(packageName).append(") ")
            .append("Screen: ").append(width).append("x").append(height).append('\n')

        if (elements.isEmpty()) {
            sb.append("No readable UI elements found. You can rely on screenshot (if attached), scroll, or go back.")
            return sb.toString()
        }

        for (el in elements) {
            val flags = buildList {
                if (el.isEditable) add("input")
                if (el.isClickable) add("click")
                if (el.isScrollable) add("scroll")
                if (el.isCheckable) add(if (el.isChecked) "checked" else "unchecked")
                if (el.isFocused) add("focused")
            }.joinToString(",")

            sb.append('[').append(el.id).append("] ")
            if (el.className.isNotBlank()) {
                sb.append(el.className)
            } else {
                sb.append("View")
            }
            if (flags.isNotEmpty()) {
                sb.append(" {").append(flags).append('}')
            }
            if (el.text.isNotEmpty()) {
                sb.append(" text=\"").append(el.text.replace("\n", " ")).append('"')
            }
            if (el.contentDesc.isNotEmpty() && el.contentDesc != el.text) {
                sb.append(" desc=\"").append(el.contentDesc.replace("\n", " ")).append('"')
            }
            if (el.resourceId.isNotEmpty()) {
                sb.append(" id=").append(el.resourceId.substringAfterLast('/'))
            }
            sb.append(" @(").append(el.centerX).append(',').append(el.centerY).append(")\n")
        }
        return sb.toString().trimEnd()
    }
}
