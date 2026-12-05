package com.snapcomplete.bubble

import android.content.Context
import android.content.SharedPreferences

/**
 * Persistent user preferences for the SnapComplete floating bubble and overlay panel.
 */
object Prefs {
    private const val PREFS_NAME = "snapcomplete_bubble_prefs"

    private const val KEY_OVERLAY_URL = "overlay_url"
    private const val KEY_BUBBLE_X = "bubble_x"
    private const val KEY_BUBBLE_Y = "bubble_y"
    private const val KEY_PANEL_X = "panel_x"
    private const val KEY_PANEL_Y = "panel_y"
    private const val KEY_PANEL_WIDTH = "panel_width"
    private const val KEY_PANEL_HEIGHT = "panel_height"
    private const val KEY_PANEL_ALPHA = "panel_alpha"
    private const val KEY_TEXT_ZOOM = "text_zoom"
    private const val KEY_COMPACT_CSS = "compact_css"
    private const val KEY_DESKTOP_UA = "desktop_ua_overlay"
    private const val KEY_BUBBLE_SIZE_DP = "bubble_size_dp"

    const val DEFAULT_URL = "https://snapcomplete.com/play/matches/overlay"
    const val MIN_BUBBLE_SIZE_DP = 28
    const val MAX_BUBBLE_SIZE_DP = 56
    const val DEFAULT_BUBBLE_SIZE_DP = 44

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getOverlayUrl(context: Context): String {
        val stored = prefs(context).getString(KEY_OVERLAY_URL, DEFAULT_URL)?.trim().orEmpty()
        return when {
            stored.isEmpty() -> DEFAULT_URL
            stored == "https://snapcomplete.com" || stored == "https://snapcomplete.com/" -> DEFAULT_URL
            else -> stored
        }
    }

    fun setOverlayUrl(context: Context, url: String) {
        val cleaned = url.trim().ifEmpty { DEFAULT_URL }
        prefs(context).edit().putString(KEY_OVERLAY_URL, cleaned).apply()
    }

    fun getBubbleX(context: Context, defaultValue: Int): Int =
        prefs(context).getInt(KEY_BUBBLE_X, defaultValue)

    fun getBubbleY(context: Context, defaultValue: Int): Int =
        prefs(context).getInt(KEY_BUBBLE_Y, defaultValue)

    fun setBubblePos(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt(KEY_BUBBLE_X, x).putInt(KEY_BUBBLE_Y, y).apply()
    }

    fun getPanelX(context: Context, defaultValue: Int): Int =
        prefs(context).getInt(KEY_PANEL_X, defaultValue)

    fun getPanelY(context: Context, defaultValue: Int): Int =
        prefs(context).getInt(KEY_PANEL_Y, defaultValue)

    fun setPanelPos(context: Context, x: Int, y: Int) {
        prefs(context).edit().putInt(KEY_PANEL_X, x).putInt(KEY_PANEL_Y, y).apply()
    }

    fun getPanelWidth(context: Context, defaultValue: Int): Int =
        prefs(context).getInt(KEY_PANEL_WIDTH, defaultValue)

    fun getPanelHeight(context: Context, defaultValue: Int): Int =
        prefs(context).getInt(KEY_PANEL_HEIGHT, defaultValue)

    fun setPanelSize(context: Context, width: Int, height: Int) {
        prefs(context).edit().putInt(KEY_PANEL_WIDTH, width).putInt(KEY_PANEL_HEIGHT, height).apply()
    }

    fun getPanelAlpha(context: Context): Float =
        prefs(context).getFloat(KEY_PANEL_ALPHA, 0.95f).coerceIn(0.45f, 1.0f)

    fun setPanelAlpha(context: Context, alpha: Float) {
        prefs(context).edit().putFloat(KEY_PANEL_ALPHA, alpha.coerceIn(0.45f, 1.0f)).apply()
    }

    fun getTextZoom(context: Context): Int =
        prefs(context).getInt(KEY_TEXT_ZOOM, 85).coerceIn(50, 150)

    fun setTextZoom(context: Context, zoom: Int) {
        prefs(context).edit().putInt(KEY_TEXT_ZOOM, zoom.coerceIn(50, 150)).apply()
    }

    fun isCompactCssEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COMPACT_CSS, true)

    fun setCompactCssEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_COMPACT_CSS, enabled).apply()
    }

    fun isDesktopUaForOverlay(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DESKTOP_UA, false)

    fun setDesktopUaForOverlay(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DESKTOP_UA, enabled).apply()
    }

    fun getBubbleSizeDp(context: Context): Int =
        prefs(context).getInt(KEY_BUBBLE_SIZE_DP, DEFAULT_BUBBLE_SIZE_DP)
            .coerceIn(MIN_BUBBLE_SIZE_DP, MAX_BUBBLE_SIZE_DP)

    fun setBubbleSizeDp(context: Context, sizeDp: Int) {
        prefs(context).edit()
            .putInt(KEY_BUBBLE_SIZE_DP, sizeDp.coerceIn(MIN_BUBBLE_SIZE_DP, MAX_BUBBLE_SIZE_DP))
            .apply()
    }
}
