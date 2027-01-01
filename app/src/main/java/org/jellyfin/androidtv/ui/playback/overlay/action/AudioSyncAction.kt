package org.jellyfin.androidtv.ui.playback.overlay.action

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.TextView
import android.widget.LinearLayout
import org.jellyfin.androidtv.util.isHandheldDevice
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.ui.playback.PlaybackController
import org.jellyfin.androidtv.ui.playback.overlay.CustomPlaybackTransportControlGlue
import org.jellyfin.androidtv.ui.playback.overlay.VideoPlayerAdapter
import java.util.Locale
import kotlin.math.roundToInt

class AudioSyncAction(
    context: Context,
    customPlaybackTransportControlGlue: CustomPlaybackTransportControlGlue,
) : CustomAction(context, customPlaybackTransportControlGlue) {
    private var popup: Dialog? = null

    init {
        initializeWithIcon(R.drawable.ic_audio_sync)
    }

    override fun handleClickAction(
        playbackController: PlaybackController,
        videoPlayerAdapter: VideoPlayerAdapter,
        context: Context,
        view: View,
    ) {
        if (!playbackController.hasInitializedVideoManager()) return
        dismissPopup()
        val overlay = videoPlayerAdapter.leanbackOverlayFragment
        overlay.setFading(false)
        overlay.setShouldShowOverlay(false)
        overlay.hideControlsOverlay(false)

        val dialog = Dialog(context)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        val density = context.resources.displayMetrics.density
        fun dp(value: Int) = (value * density).roundToInt()
        val indicator = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(12), dp(24), dp(12))
            minWidth = dp(270)
            background = GradientDrawable().apply {
                setColor(0xD9000000.toInt())
                cornerRadius = dp(12).toFloat()
            }
            isFocusable = true
            isFocusableInTouchMode = true
        }
        fun update() {
            val offset = playbackController.audioSyncOffsetMs
            val number = if (offset == 0) "0 ms" else String.format(Locale.US, "%+d ms", offset)
            indicator.text = if (context.isHandheldDevice()) number else "‹     $number     ›"
            indicator.contentDescription = "Audio sync $number. Left or right to adjust by 25 milliseconds. Back to close."
        }
        fun adjust(change: Int) {
            playbackController.audioSyncOffsetMs =
                (playbackController.audioSyncOffsetMs + change).coerceIn(-2000, 2000)
            update()
        }
        update()
        if (context.isHandheldDevice()) {
            indicator.minWidth = dp(125)
            indicator.background = null
            indicator.setPadding(dp(8), dp(12), dp(8), dp(12))
            val row = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = GradientDrawable().apply {
                    setColor(0xD9000000.toInt())
                    cornerRadius = dp(12).toFloat()
                }
            }
            fun arrow(label: String, change: Int, description: String) = TextView(context).apply {
                text = label
                textSize = 30f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                contentDescription = description
                setOnClickListener { adjust(change) }
                isFocusable = true
            }
            row.addView(arrow("‹", -25, "Decrease audio sync by 25 milliseconds"), LinearLayout.LayoutParams(dp(60), dp(60)))
            row.addView(indicator, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
            row.addView(arrow("›", 25, "Increase audio sync by 25 milliseconds"), LinearLayout.LayoutParams(dp(60), dp(60)))
            dialog.setContentView(row)
        } else dialog.setContentView(indicator)
        dialog.setCanceledOnTouchOutside(false)
        dialog.setOnKeyListener { _, keyCode, event ->
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val change = if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -25 else 25
                        adjust(change)
                    }
                    true
                }
                // Back closes only the dialog using its normal cancellation behavior.
                else -> false
            }
        }
        dialog.setOnDismissListener {
            popup = null
            if (overlay.isAdded && overlay.view != null) {
                overlay.setShouldShowOverlay(true)
                overlay.setFading(true)
                overlay.hideControlsOverlay(false)
            }
        }
        popup = dialog
        dialog.show()
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setGravity(Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
            setLayout(WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT)
            attributes = attributes.apply { y = dp(48) }
        }
        indicator.requestFocus()
    }

    fun dismissPopup() {
        popup?.dismiss()
    }
}
