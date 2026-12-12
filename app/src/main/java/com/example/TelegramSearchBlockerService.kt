package com.example

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class TelegramSearchBlockerService : AccessibilityService() {

    private var lastBlockTime = 0L

    companion object {
        const val PREF_NAME = "TelegramGuardPrefs"
        const val KEY_BLOCKING_ENABLED = "blocking_enabled"

        var isServiceRunning = false
            private set
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isServiceRunning = true
    }

    override fun onDestroy() {
        super.onDestroy()
        isServiceRunning = false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return

        val prefs = getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val isEnabled = prefs.getBoolean(KEY_BLOCKING_ENABLED, true)
        if (!isEnabled) return

        val packageName = event.packageName?.toString() ?: return
        if (packageName != "org.telegram.messenger") return

        val now = System.currentTimeMillis()
        if (now - lastBlockTime < 300) {
            return // 300ms cooldown
        }

        // 1. Quick check on event source node
        val source = event.source
        if (source != null) {
            try {
                if (isSearchNode(source)) {
                    lastBlockTime = now
                    performGlobalAction(GLOBAL_ACTION_BACK)
                    source.recycle()
                    return
                }
            } catch (e: Exception) {
                // ignore
            } finally {
                source.recycle()
            }
        }

        // 2. Comprehensive check on root window
        val rootNode = rootInActiveWindow ?: return
        try {
            val screenHeight = resources.displayMetrics.heightPixels
            if (isSearchScreenOrBarPresent(rootNode, screenHeight)) {
                lastBlockTime = now
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
        } finally {
            rootNode.recycle()
        }
    }

    private fun isSearchNode(node: AccessibilityNodeInfo): Boolean {
        val text = node.text?.toString()?.lowercase() ?: ""
        val desc = node.contentDescription?.toString()?.lowercase() ?: ""
        val viewId = node.viewIdResourceName?.lowercase() ?: ""
        
        if (isMessageInputText(text, desc, viewId)) return false

        return viewId.contains("search") ||
               text.contains("search") || text.contains("بحث") ||
               desc.contains("search") || desc.contains("بحث") ||
               desc.contains("find")
    }

    private fun isSearchScreenOrBarPresent(node: AccessibilityNodeInfo, screenHeight: Int): Boolean {
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(node)

        var foundSearchIndicator = false
        var foundMessageField = false

        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()

            val text = current.text?.toString()?.lowercase() ?: ""
            val desc = current.contentDescription?.toString()?.lowercase() ?: ""
            val viewId = current.viewIdResourceName?.lowercase() ?: ""
            val className = current.className?.toString()?.lowercase() ?: ""

            val rect = Rect()
            current.getBoundsInScreen(rect)

            if (isMessageInput(text, desc, viewId, rect, screenHeight)) {
                foundMessageField = true
            }

            if (isSearchIndicator(text, desc, viewId, className, rect, screenHeight)) {
                foundSearchIndicator = true
            }

            for (i in 0 until current.childCount) {
                val child = current.getChild(i)
                if (child != null) {
                    queue.add(child)
                }
            }
            if (current != node) {
                current.recycle()
            }
        }

        return foundSearchIndicator && !foundMessageField
    }

    private fun isSearchIndicator(text: String, desc: String, viewId: String, className: String, rect: Rect, screenHeight: Int): Boolean {
        val searchKeywords = listOf("search", "بحث", "find", "بحث عن", "global_search", "menu_search")
        
        val matchesKeyword = searchKeywords.any { text.contains(it) || desc.contains(it) || viewId.contains(it) }
        val isEditText = className.contains("edittext") || viewId.contains("search")

        // Search bars are typically near the top or actively focused
        return matchesKeyword || (isEditText && viewId.contains("search"))
    }

    private fun isMessageInput(text: String, desc: String, viewId: String, rect: Rect, screenHeight: Int): Boolean {
        val chatKeywords = listOf("message", "رسالة", "broadcast", "تعليق", "comment", "send", "محادثة")
        val isBottomArea = rect.top > screenHeight * 0.7

        val matchesChat = chatKeywords.any { text.contains(it) || desc.contains(it) || viewId.contains("message") || viewId.contains("chat") || viewId.contains("input") }
        return matchesChat && isBottomArea
    }

    private fun isMessageInputText(text: String, desc: String, viewId: String): Boolean {
        val chatKeywords = listOf("message", "رسالة", "broadcast", "تعليق", "comment", "send")
        return chatKeywords.any { text.contains(it) || desc.contains(it) || viewId.contains("message") }
    }

    override fun onInterrupt() {
        isServiceRunning = false
    }
}
