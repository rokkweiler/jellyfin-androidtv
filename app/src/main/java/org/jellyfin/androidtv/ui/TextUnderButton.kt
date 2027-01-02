package org.jellyfin.androidtv.ui

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import android.widget.RelativeLayout
import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.databinding.TextUnderButtonBinding
import org.jellyfin.androidtv.util.AndroidVersion
import org.jellyfin.androidtv.util.dp

class TextUnderButton @JvmOverloads constructor(
	context: Context,
	attrs: AttributeSet? = null,
	defStyleAttr: Int = 0,
	defStyleRes: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr, defStyleRes) {
	val binding = TextUnderButtonBinding.inflate(LayoutInflater.from(context), this, true)

	init {
		isFocusable = true
		isFocusableInTouchMode = true
		descendantFocusability = FOCUS_BLOCK_DESCENDANTS
		if (AndroidVersion.isAtLeastO) defaultFocusHighlightEnabled = false
	}

	fun setLabel(text: String?) {
		binding.label.isVisible = text != null
		binding.label.text = text
		binding.imageButton.contentDescription = text
	}

	private var iconRes = 0
	private var isPill = false

	/** Show as a small colored button with the label next to the icon. */
	fun showAsPill() {
		isPill = true
		val root = binding.root as RelativeLayout
		root.layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, 32.dp(context))
		root.setPadding(8.dp(context), 0, 12.dp(context), 0)
		binding.imageButton.apply {
			background = null
			setPadding(0, 0, 0, 0)
			layoutParams = RelativeLayout.LayoutParams(18.dp(context), 18.dp(context)).apply {
				addRule(RelativeLayout.CENTER_VERTICAL)
				addRule(RelativeLayout.ALIGN_PARENT_START)
				marginEnd = 6.dp(context)
			}
		}
		binding.label.apply {
			alpha = 1f
			maxLines = 1
			textSize = 13f
			setPadding(0, 0, 0, 0)
			isDuplicateParentStateEnabled = true
			layoutParams = RelativeLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
				addRule(RelativeLayout.CENTER_VERTICAL)
				addRule(RelativeLayout.END_OF, binding.imageButton.id)
			}
		}
		updatePillColors()
	}

	@Suppress("MagicNumber")
	private fun updatePillColors() {
		if (!isPill) return
		val color = when (iconRes) {
			R.drawable.ic_play -> 0xFF2E9E5B
			R.drawable.ic_resume -> 0xFF2F7DD1
			R.drawable.ic_trailer -> 0xFF7E57C2
			R.drawable.ic_watch -> 0xFF1F8A8A
			R.drawable.ic_heart -> 0xFFC2477F
			R.drawable.ic_delete, R.drawable.ic_trash -> 0xFFB53A3A
			R.drawable.ic_starr_download -> 0xFF2F7DD1
			R.drawable.ic_guide -> 0xFFC77722
			else -> 0xFF59606E
		}.toInt()
		val focused = intArrayOf(android.R.attr.state_focused)
		val activated = intArrayOf(android.R.attr.state_activated)
		fun shape(fill: Int, stroke: Int? = null) = GradientDrawable().apply {
			cornerRadius = 16.dp(context).toFloat()
			setColor(fill)
			if (stroke != null) setStroke(2.dp(context), stroke)
		}
		binding.root.background = StateListDrawable().apply {
			addState(focused, shape(Color.WHITE))
			// Watched and favorite stand out when they're on
			addState(activated, shape(color, Color.WHITE))
			addState(intArrayOf(), shape(color))
		}
		val content = ColorStateList(arrayOf(focused, intArrayOf()), intArrayOf(0xFF202127.toInt(), Color.WHITE))
		binding.label.setTextColor(content)
		binding.imageButton.imageTintList = content
	}

	fun setIcon(@DrawableRes resource: Int, maxHeight: Int? = null) {
		iconRes = resource
		updatePillColors()
		binding.imageButton.setImageResource(resource)
		binding.imageButton.maxHeight = maxHeight ?: Int.MAX_VALUE
	}

	fun setPadding(padding: Int?) {
		binding.imageButton.setPadding(padding?.dp(context) ?: 0)
	}

	companion object {
		@JvmStatic
		@Suppress("LongParameterList")
		fun create(
			context: Context,
			@DrawableRes icon: Int,
			maxHeight: Int? = null,
			padding: Int? = null,
			label: String? = null,
			onClickListener: OnClickListener
		) = TextUnderButton(context).apply {
			setLabel(label)
			setIcon(icon, maxHeight)
			setPadding(padding)
			setOnClickListener(onClickListener)
		}
	}
}
