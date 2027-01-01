package org.jellyfin.androidtv.ui.starr

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.leanback.widget.ArrayObjectAdapter
import androidx.leanback.widget.HeaderItem
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.Presenter
import androidx.leanback.widget.Row
import org.jellyfin.androidtv.ui.presentation.MutableObjectAdapter
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.R
import org.jellyfin.androidtv.integration.starr.StarrDiscover
import org.jellyfin.androidtv.integration.starr.StarrFilm
import org.jellyfin.androidtv.ui.AsyncImageView
import org.json.JSONArray
import org.json.JSONObject

private data class Credit(val name: String, val role: String, val photo: String?)

private fun credits(data: JSONObject, key: String): List<Credit> {
    val array = data.optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).mapNotNull { index ->
        val person = array.optJSONObject(index) ?: return@mapNotNull null
        val name = person.optString("name").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        val character = person.optString("character").takeUnless { it.isBlank() || it == "null" }
        val jobs = person.optJSONArray("jobs") ?: JSONArray()
        val role = if (key == "cast") character?.let { "Plays: $it" }.orEmpty()
            else (0 until jobs.length()).map { jobs.optString(it) }.filter { it.isNotBlank() }.joinToString(", ")
        val photo = person.optString("photo").takeIf { it.matches(Regex("/[A-Za-z0-9_.-]+")) }
            ?.let { "https://image.tmdb.org/t/p/w185" + it }
        Credit(name, role, photo)
    }
}

/** Render the same two rows on TV Leanback and the handset's native touch carousels. */
fun addStarrPeopleRows(fragment: Fragment, film: StarrFilm, rows: MutableObjectAdapter<Row>) {
    val cast = ArrayObjectAdapter(CreditPresenter())
    val crew = ArrayObjectAdapter(CreditPresenter())
    val castRow = ListRow(HeaderItem(10L, "Cast"), cast)
    val crewRow = ListRow(HeaderItem(11L, "Crew"), crew)
    val fallback = credits(JSONObject(film.json), "cast")
    if (fallback.isNotEmpty()) {
        cast.addAll(0, fallback)
        rows.add(castRow)
    }
    fragment.viewLifecycleOwner.lifecycleScope.launch {
        try {
            val people = StarrDiscover.people(fragment.requireContext(), film)
            val actors = credits(people, "cast")
            val workers = credits(people, "crew")
            if (actors.isNotEmpty()) {
                // Preserve the existing row and its focus while photos arrive.
                actors.forEachIndexed { index, credit ->
                    if (index < cast.size()) cast.replace(index, credit) else cast.add(credit)
                }
                if (cast.size() > actors.size) cast.removeItems(actors.size, cast.size() - actors.size)
                if (fallback.isEmpty()) rows.add(castRow)
            }
            if (workers.isNotEmpty()) {
                crew.addAll(0, workers)
                rows.add(crewRow)
            }
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Keep the cached cast if Starr/TMDB is busy or unavailable. */ }
    }
}

private class CreditPresenter : Presenter() {
    private class Holder(val column: LinearLayout, val image: AsyncImageView,
                         val name: TextView, val role: TextView) : ViewHolder(column)

    override fun onCreateViewHolder(parent: ViewGroup): ViewHolder {
        val context = parent.context
        fun dp(value: Int) = (value * context.resources.displayMetrics.density + .5f).toInt()
        fun background(focused: Boolean) = GradientDrawable().apply {
            setColor(if (focused) 0xFF393440.toInt() else Color.TRANSPARENT)
            cornerRadius = dp(7).toFloat()
            if (focused) setStroke(dp(2), Color.WHITE)
        }
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(dp(100), ViewGroup.LayoutParams.WRAP_CONTENT)
            isFocusable = true
            isFocusableInTouchMode = false
            setPadding(dp(3), dp(3), dp(3), dp(3))
            this.background = background(false)
            onFocusChangeListener = View.OnFocusChangeListener { view, focused -> view.background = background(focused) }
        }
        val image = AsyncImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(130))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                setColor(0xFF343438.toInt())
                cornerRadius = dp(7).toFloat()
            }
            clipToOutline = true
        }
        val name = TextView(context).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            setPadding(0, dp(4), 0, 0)
        }
        val role = TextView(context).apply {
            setTextColor(0xFFCCCCCC.toInt())
            textSize = 11f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            minLines = 2
        }
        column.addView(image)
        column.addView(name)
        column.addView(role)
        return Holder(column, image, name, role)
    }

    override fun onBindViewHolder(viewHolder: ViewHolder, item: Any?) {
        val holder = viewHolder as Holder
        val credit = item as Credit
        holder.name.text = credit.name
        holder.role.text = credit.role
        holder.image.load(credit.photo, placeholder = ContextCompat.getDrawable(holder.image.context, R.drawable.ic_user))
        holder.column.contentDescription = listOf(credit.name, credit.role).filter { it.isNotBlank() }.joinToString(", ")
    }

    override fun onUnbindViewHolder(viewHolder: ViewHolder) {
        val holder = viewHolder as Holder
        holder.image.load(null)
    }
}
