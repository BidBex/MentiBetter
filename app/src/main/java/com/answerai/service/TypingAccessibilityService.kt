package com.answerai.service

import android.accessibilityservice.AccessibilityService
import android.os.Bundle
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * Types an answer into the focused editable field of the app underneath the overlay.
 *
 * It only ever SETS TEXT. It never performs a click, tap or submit action, so the user stays in
 * control of actually sending the answer. The service holds no state beyond a static reference to
 * the running instance, used by the assistant to request a type.
 */
class TypingAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        instance = this
        Log.d(TAG, "Typing accessibility service connected")
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    // We do not react to events; typing is driven on demand from the assistant.
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    /**
     * Put [text] into the current editable field without submitting.
     * @return true if an editable field was found and filled.
     */
    fun typeIntoFocusedField(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val target = findEditable(root) ?: run {
            root.recycle()
            return false
        }
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        val ok = target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT.toInt(), args)
        if (target !== root) target.recycle()
        root.recycle()
        return ok
    }

    /** Prefer the focused editable field; otherwise the first editable field on screen. */
    private fun findEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { if (it.isEditableSafe()) return it else it.recycle() }
        return firstEditable(root)
    }

    private fun firstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditableSafe()) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            val found = firstEditable(child)
            if (found != null) {
                if (found !== child) child.recycle()
                return found
            }
            child.recycle()
        }
        return null
    }

    private fun AccessibilityNodeInfo.isEditableSafe(): Boolean =
        isEditable && isVisibleToUser && isEnabled

    companion object {
        private const val TAG = "TypingA11yService"

        @Volatile
        private var instance: TypingAccessibilityService? = null

        val isConnected: Boolean get() = instance != null

        /**
         * Types [text] into the focused field if the service is running.
         * @return true on success, false if the service is off or no field was found.
         */
        fun type(text: String): Boolean = instance?.typeIntoFocusedField(text) ?: false
    }
}
