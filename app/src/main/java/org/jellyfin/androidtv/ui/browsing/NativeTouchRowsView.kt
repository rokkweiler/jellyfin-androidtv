package org.jellyfin.androidtv.ui.browsing

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.view.View
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.graphics.Rect
import android.widget.HorizontalScrollView
import kotlin.math.abs
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.leanback.widget.ItemBridgeAdapter
import androidx.leanback.widget.ListRow
import androidx.leanback.widget.ObjectAdapter
import androidx.leanback.widget.OnItemViewClickedListener
import androidx.leanback.widget.OnItemViewSelectedListener
import androidx.leanback.widget.Row
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.jellyfin.androidtv.ui.itemdetail.MyDetailsOverviewRow
import org.jellyfin.androidtv.ui.itemhandling.ItemRowAdapter
import org.jellyfin.androidtv.ui.presentation.MyDetailsOverviewRowPresenter
import java.util.IdentityHashMap

/** Native touch scrolling with no Leanback selection alignment. */
class NativeTouchRowsView(context: Context) : ScrollView(context) {
    private val column = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private data class Entry(val view: View, val release: () -> Unit)
    private val entries = IdentityHashMap<Row, Entry>()
    private var source: ObjectAdapter? = null
    private var detailsPresenter: MyDetailsOverviewRowPresenter? = null
    private var clicked: OnItemViewClickedListener? = null
    private var selected: OnItemViewSelectedListener? = null
    private val refresh = Runnable { reconcile() }
    private val observer = observer { removeCallbacks(refresh); post(refresh) }
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var overCarousel = false
    private var gestureAxis = 0 // undecided, horizontal, vertical

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        isFocusable = false
        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
        addView(column, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
    }
    private fun isOverHorizontal(view: View, rawX: Int, rawY: Int): Boolean {
        val rect = Rect()
        if (!view.getGlobalVisibleRect(rect) || !rect.contains(rawX, rawY)) return false
        if (view is HorizontalScrollView || (view is RecyclerView && view.layoutManager?.canScrollHorizontally() == true))
            return true
        if (view is ViewGroup) for (i in 0 until view.childCount)
            if (isOverHorizontal(view.getChildAt(i), rawX, rawY)) return true
        return false
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                downY = event.y
                gestureAxis = 0
                overCarousel = isOverHorizontal(column, event.rawX.toInt(), event.rawY.toInt())
                val intercepted = super.onInterceptTouchEvent(event)
                // A previous vertical fling shouldn't steal a new carousel swipe.
                return if (overCarousel) false else intercepted
            }
            MotionEvent.ACTION_MOVE -> if (overCarousel) {
                if (gestureAxis == 0) {
                    val dx = abs(event.x - downX)
                    val dy = abs(event.y - downY)
                    if (dx > touchSlop && dx >= dy) gestureAxis = 1
                    else if (dy > touchSlop * 1.6f && dy > dx * 1.25f) gestureAxis = 2
                    else if (maxOf(dx, dy) < touchSlop * 2.5f) return false
                    else gestureAxis = if (dx >= dy * .8f) 1 else 2
                }
                if (gestureAxis == 1) return false
            }
            MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_UP -> {
                gestureAxis = 0
                overCarousel = false
            }
        }
        return super.onInterceptTouchEvent(event)
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + .5f).toInt()
    private fun observer(onChange: () -> Unit) = object : ObjectAdapter.DataObserver() {
        override fun onChanged() = onChange()
        override fun onItemRangeChanged(positionStart: Int, itemCount: Int) = onChange()
        override fun onItemRangeInserted(positionStart: Int, itemCount: Int) = onChange()
        override fun onItemRangeRemoved(positionStart: Int, itemCount: Int) = onChange()
        override fun onItemMoved(fromPosition: Int, toPosition: Int) = onChange()
    }
    fun bind(adapter: ObjectAdapter, presenter: MyDetailsOverviewRowPresenter?,
             onClick: OnItemViewClickedListener?, onSelect: OnItemViewSelectedListener?) {
        release()
        source = adapter
        detailsPresenter = presenter
        clicked = onClick
        selected = onSelect
        adapter.registerObserver(observer)
        reconcile()
    }
    fun release() {
        removeCallbacks(refresh)
        source?.unregisterObserver(observer)
        source = null
        entries.values.forEach { it.release() }
        entries.clear()
        column.removeAllViews()
        detailsPresenter = null
        clicked = null
        selected = null
    }
    private fun detailHeight(): Int =
        if (resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT ||
            resources.configuration.screenWidthDp < 600) LayoutParams.WRAP_CONTENT
        else dp(maxOf(360, resources.configuration.screenHeightDp - 32))

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        entries.forEach { (row, entry) ->
            if (row is MyDetailsOverviewRow)
                entry.view.layoutParams = entry.view.layoutParams.apply { height = detailHeight() }
        }
    }
    private fun reconcile() {
        val adapter = source ?: return
        val rows = (0 until adapter.size()).mapNotNull { adapter[it] as? Row }
        entries.keys.filter { existing -> rows.none { it === existing } }.forEach { row ->
            entries.remove(row)?.let { entry -> column.removeView(entry.view); entry.release() }
        }
        rows.forEachIndexed { index, row ->
            val entry = entries[row] ?: createEntry(row)?.also { entries[row] = it } ?: return@forEachIndexed
            val v = entry.view
            val target = index.coerceAtMost(column.childCount)
            if (v.parent == null) column.addView(v, target, LinearLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, if (row is MyDetailsOverviewRow) detailHeight() else LayoutParams.WRAP_CONTENT))
            else if (column.indexOfChild(v) != target) {
                column.removeView(v)
                column.addView(v, target.coerceAtMost(column.childCount))
            }
        }
    }
    private fun createEntry(row: Row): Entry? = when (row) {
        is MyDetailsOverviewRow -> {
            val presenter = detailsPresenter ?: error("Missing details presenter")
            val holder = presenter.createTouchViewHolder(column, row)
            Entry(holder.view) {}
        }
        is ListRow -> createCarousel(row)
        else -> null
    }
    private fun createCarousel(row: ListRow): Entry {
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(12), 0, dp(10))
        }
        row.headerItem?.name?.let { title ->
            container.addView(TextView(context).apply {
                text = title
                textSize = 18f
                setTextColor(Color.WHITE)
                setPadding(dp(14), 0, dp(14), dp(8))
            }, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        val grid = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context, RecyclerView.HORIZONTAL, false)
            isNestedScrollingEnabled = false
            isFocusable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            preserveFocusAfterLayout = false
            clipToPadding = true
            setPadding(dp(14), 0, dp(14), 0)
            itemAnimator = null
            overScrollMode = View.OVER_SCROLL_NEVER
            addItemDecoration(object : RecyclerView.ItemDecoration() {
                override fun getItemOffsets(outRect: android.graphics.Rect, view: View,
                                            parent: RecyclerView, state: RecyclerView.State) {
                    if (parent.getChildAdapterPosition(view) > 0) outRect.left = dp(8)
                }
            })
        }
        val bridge = ItemBridgeAdapter()
        bridge.setAdapter(row.adapter)
        bridge.setAdapterListener(object : ItemBridgeAdapter.AdapterListener() {
            override fun onBind(holder: ItemBridgeAdapter.ViewHolder) {
                holder.itemView.layoutParams = RecyclerView.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)
                val card = holder.viewHolder.view
                card.isFocusable = false
                card.isFocusableInTouchMode = false
                card.setOnClickListener {
                    selected?.onItemSelected(holder.viewHolder, holder.item, null, row)
                    clicked?.onItemClicked(holder.viewHolder, holder.item, null, row)
                }
                card.setOnLongClickListener {
                    selected?.onItemSelected(holder.viewHolder, holder.item, null, row)
                    true
                }
            }
            override fun onUnbind(holder: ItemBridgeAdapter.ViewHolder) {
                holder.viewHolder.view.setOnClickListener(null)
                holder.viewHolder.view.setOnLongClickListener(null)
            }
        })
        grid.adapter = bridge
        grid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                val last = (recyclerView.layoutManager as LinearLayoutManager).findLastVisibleItemPosition()
                if (last != RecyclerView.NO_POSITION && dx != 0)
                    (row.adapter as? ItemRowAdapter)?.loadMoreItemsIfNeeded(last)
            }
        })
        container.addView(grid, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        val visibilityUpdate = Runnable { container.visibility = if (row.adapter.size() == 0) View.GONE else View.VISIBLE }
        val rowObserver = observer { container.removeCallbacks(visibilityUpdate); container.post(visibilityUpdate) }
        row.adapter.registerObserver(rowObserver)
        visibilityUpdate.run()
        return Entry(container) {
            container.removeCallbacks(visibilityUpdate)
            row.adapter.unregisterObserver(rowObserver)
            grid.adapter = null
            bridge.setAdapter(null)
        }
    }
}
