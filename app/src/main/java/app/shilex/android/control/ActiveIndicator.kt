package app.shilex.android.control

import android.graphics.PixelFormat
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import app.shilex.android.Diag

/**
 * During a [ControlSession] this keeps the display on (FLAG_KEEP_SCREEN_ON) in any app. Nothing is drawn:
 * the old "JARVIS active" chip at the top was removed because it stayed on screen; the floating orb
 * (draggable, Settings) and the "using your phone · Stop" strip show what JARVIS is doing. The 1 px
 * window is fully transparent and lets every touch through. It doesn't change the phone's
 * screen-timeout setting, and it goes away when the session ends.
 */
class ActiveIndicator(private val service: ControlService) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private var view: View? = null

    fun show() {
        if (view != null) return
        val chip = View(service).apply {
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            keepScreenOn = true
        }
        val params = WindowManager.LayoutParams(
            1,
            1,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
        }
        runCatching { windows.addView(chip, params) }
            .onSuccess { view = chip }
            .onFailure { Diag.w("session: indicator failed (${it.javaClass.simpleName})") }
    }

    fun hide() {
        val chip = view ?: return
        view = null
        runCatching { windows.removeView(chip) }
    }
}
