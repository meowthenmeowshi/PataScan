package com.patascan

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.Window
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

/** The bars that every phone lays over an app: the clock at the top, going back at the bottom. */
object PhoneBars {

    /** Has to be called before the app starts. The class that knows about the bars is not open to other packages. */
    fun show(buttons: Boolean) {
        val type = Class.forName("org.robolectric.shadows.SystemUi")
        fun kind(name: String) = type.getField(name).apply { isAccessible = true }.get(null)
        val ui = type.getMethod("systemUiForDefaultDisplay").apply { isAccessible = true }.invoke(null)
        type.methods.first { it.name == "setBehavior" }.apply { isAccessible = true }
            .invoke(ui, kind("STANDARD_STATUS_BAR"), kind(if (buttons) "THREE_BUTTON_NAVIGATION" else "GESTURAL_NAVIGATION"))
    }

    /** Draws them the way the phone would, in the light or dark colour the app has asked for. */
    fun draw(c: Canvas, window: Window, width: Int, height: Int) {
        val insets = ViewCompat.getRootWindowInsets(window.decorView) ?: return
        val top = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top.toFloat()
        val bottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom.toFloat()
        val asked = WindowCompat.getInsetsController(window, window.decorView)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG)
        ink.color = if (asked.isAppearanceLightStatusBars) Color.BLACK else Color.WHITE
        ink.textSize = top * 0.55f
        c.drawText("10:24", top * 0.7f, top * 0.7f, ink)
        c.drawRoundRect(RectF(width - top * 1.5f, top * 0.3f, width - top * 0.7f, top * 0.72f), 4f, 4f, ink)
        ink.color = if (asked.isAppearanceLightNavigationBars) Color.BLACK else Color.WHITE
        val y = height - bottom / 2
        if (bottom < top * 1.2f) c.drawRoundRect(RectF(width * 0.35f, y - 4, width * 0.65f, y + 4), 4f, 4f, ink)
        else {
            ink.style = Paint.Style.STROKE
            ink.strokeWidth = 4f
            for (i in 0..2) c.drawCircle(width * (0.2f + 0.3f * i), y, bottom * 0.17f, ink)
        }
    }
}
