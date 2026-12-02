package com.hydra.assistant

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.delay
import java.util.Locale

class ControlsAccessibility : AccessibilityService() {
    companion object { var instance: ControlsAccessibility? = null; private set }
    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) { /* no content recording */ }
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
    fun lock(): Boolean = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)

    private val names = setOf("hotspot", "mobile hotspot", "wi-fi hotspot", "wifi hotspot", "personal hotspot")
    private data class Tile(val node: AccessibilityNodeInfo, val state: Boolean?)
    private fun findTile(): Tile? {
        val root = rootInActiveWindow ?: return null
        if (root.packageName?.toString() != "com.android.systemui") return null
        fun walk(n: AccessibilityNodeInfo): Tile? {
            val text = n.text?.toString()?.trim()?.lowercase(Locale.ROOT)
            val desc = n.contentDescription?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val descName = desc.substringBefore(',').trim()
            if (text in names || descName in names) {
                var current: AccessibilityNodeInfo? = n
                repeat(4) {
                    val candidate = current ?: return@repeat
                    if (candidate.isClickable && candidate.isEnabled) {
                        val stateText = candidate.stateDescription?.toString()?.trim()?.lowercase(Locale.ROOT)
                        val fullDesc = candidate.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
                        val state = when {
                            candidate.isCheckable -> candidate.isChecked
                            stateText in setOf("on", "active", "enabled") || Regex("(?:^|,\\s*)(on|active|enabled)(?:,|$)").containsMatchIn(fullDesc) -> true
                            stateText in setOf("off", "inactive", "disabled") || Regex("(?:^|,\\s*)(off|inactive|disabled)(?:,|$)").containsMatchIn(fullDesc) -> false
                            else -> null
                        }
                        return Tile(candidate, state)
                    }
                    current = candidate.parent
                }
            }
            for (i in 0 until n.childCount) n.getChild(i)?.let { walk(it)?.let { found -> return found } }
            return null
        }
        return walk(root)
    }
    suspend fun setHotspot(enabled: Boolean): String {
        if (requireNotNull(getSystemService(KeyguardManager::class.java)).isKeyguardLocked) return "Code C: unlock phone before hotspot control"
        if (!performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)) return "Code C: Quick Settings could not open"
        var tile: Tile? = null
        repeat(12) { if (tile == null) { delay(250); tile = findTile() } }
        val selected = tile ?: return "Code C: add Hotspot to the first Quick Settings page (English label)"
        if (selected.state == null) return "Code C: tile state unknown; no toggle performed. Use the tile manually."
        if (selected.state == enabled) return "Code C: hotspot already ${if (enabled) "on" else "off"}"
        if (!selected.node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return "Code C: system rejected hotspot action"
        repeat(15) {
            delay(300)
            if (findTile()?.state == enabled) return "Code C: hotspot ${if (enabled) "on" else "off"} (tile verified)"
        }
        return "Code C: toggle requested; hotspot state unverified. Check Quick Settings."
    }
}
