package com.reelix.app.ui.theme.coverflow

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.reelix.app.ui.component.HomeHistoryView
import com.reelix.app.ui.theme.layout.DetailThemeSlots
import com.reelix.app.ui.theme.layout.DetailThemeState
import com.reelix.app.ui.theme.layout.HistoryArrangement
import com.reelix.app.ui.theme.layout.HistoryCardStyle
import com.reelix.app.ui.theme.layout.HistoryPresentation
import com.reelix.app.ui.theme.layout.HomeThemeSlots
import com.reelix.app.ui.theme.layout.HomeThemeState
import com.reelix.app.ui.theme.layout.NativeThemeId
import com.reelix.app.ui.theme.layout.NativeThemeLayout
import com.reelix.app.ui.theme.layout.NativeThemePalette
import com.reelix.app.ui.theme.layout.PlayButtonStyle
import com.reelix.app.ui.theme.layout.ThemeLayoutBinding
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 首页-only「立体海报」主题。
 *
 * 详情页在 MainActivity 层就不会拿到这个主题（传 null 走默认布局），
 * 这里的 installDetail 只是防御性兜底，避免未来误用时崩溃。
 */
class CoverFlowThemeLayout : NativeThemeLayout {
    override val id = NativeThemeId.COVERFLOW
    override val palette = NativeThemePalette(
        background = 0xFF080809.toInt(),
        surface = 0xFF1C1C20.toInt(),
        raisedSurface = 0xFF2C2C31.toInt(),
        primaryText = 0xFFF7F7F8.toInt(),
        secondaryText = 0xFFD4D4D8.toInt(),
        accent = 0xFFFFB020.toInt(),
        onAccent = 0xFF171106.toInt(),
        focusRing = Color.WHITE,
        play = PlayButtonStyle(
            normalFill = Color.WHITE,
            normalText = 0xFF121212.toInt(),
            focusedFill = 0xFFFFB020.toInt(),
            focusedText = 0xFF171106.toInt(),
            focusRing = Color.WHITE,
            focusStrokePx = 2,
            progressFill = 0xFFFFB020.toInt(),
        ),
    )

    override fun installHome(slots: HomeThemeSlots): ThemeLayoutBinding<HomeThemeState> {
        val metrics = slots.root.resources.displayMetrics
        val scale = min(metrics.widthPixels / 1920f, metrics.heightPixels / 1080f)
            .coerceIn(0.55f, 1.15f)
        fun px(reference: Number): Int = (reference.toFloat() * scale).roundToInt().coerceAtLeast(1)

        val card = HistoryCardStyle(
            imageWidthPx = px(228),
            imageHeightPx = px(342),
            gapPx = px(10),
            titleTextPx = px(24).toFloat(),
            subtitleTextPx = px(18).toFloat(),
            titleGapPx = px(10),
            subtitleGapPx = px(4),
            overlayTitle = true,
            cornerRadiusPx = px(14),
            focusStrokePx = px(4),
            focusOutsetPx = px(6),
            progressHeightPx = px(6),
        )
        slots.configureHistory(
            HistoryPresentation(
                arrangement = HistoryArrangement.POSTER_RAIL,
                preferredColumns = 7,
                cardWidthDp = 228,
                cardHeightDp = 392,
                gapDp = 0,
                cardStyle = card,
                posterSizeApplied = true,
            )
        )
        (slots.history as? HomeHistoryView)?.setCoverFlowEnabled(true)

        val surface = CoverFlowHomeSurface(slots, palette, scale)
        slots.root.setBackgroundColor(palette.background)
        slots.root.addView(surface, FrameLayout.LayoutParams(-1, -1))
        slots.root.addView(slots.emptyState, FrameLayout.LayoutParams(-1, -1))

        return object : ThemeLayoutBinding<HomeThemeState> {
            private var disposed = false
            override fun update(state: HomeThemeState) {
                if (disposed) return
                surface.render(state)
            }

            override fun dispose() {
                if (disposed) return
                disposed = true
                (slots.history as? HomeHistoryView)?.setCoverFlowEnabled(false)
            }
        }
    }

    override fun installDetail(slots: DetailThemeSlots): ThemeLayoutBinding<DetailThemeState> {
        // 正常路径不会走到这里：COVERFLOW 只传给 HomeView，详情传 null。
        slots.root.setBackgroundColor(palette.background)
        slots.root.addView(slots.backdrop, FrameLayout.LayoutParams(-1, -1))
        slots.scroll.isFillViewport = true
        slots.root.addView(slots.scroll, FrameLayout.LayoutParams(-1, -1))
        return object : ThemeLayoutBinding<DetailThemeState> {
            override fun update(state: DetailThemeState) {
                slots.foregroundPoster.visibility =
                    if (state.hasPoster && !state.hasBackdrop) View.VISIBLE else View.GONE
            }
            override fun dispose() = Unit
        }
    }
}

private class CoverFlowHomeSurface(
    private val slots: HomeThemeSlots,
    private val palette: NativeThemePalette,
    private val scale: Float,
) : ViewGroup(slots.root.context) {

    private val scrim = CoverFlowScrim(context)
    private val actions = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val resumeRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    init {
        clipChildren = false
        clipToPadding = false
        setBackgroundColor(palette.background)

        addView(slots.artwork)
        addView(scrim)
        addView(slots.foregroundPoster)
        addView(slots.metadata)
        addView(slots.title)
        slots.overview?.let { addView(it) }

        slots.detail.visibility = View.GONE
        slots.play.visibility = View.GONE
        slots.play.isFocusable = false
        slots.play.isFocusableInTouchMode = false
        actions.visibility = View.GONE
        actions.addView(slots.play, LinearLayout.LayoutParams(px(228), px(58)))
        addView(actions)

        slots.resumeLabel?.let { resumeRow.addView(it, LinearLayout.LayoutParams(-2, -2)) }
        resumeRow.addView(View(context), LinearLayout.LayoutParams(px(14), 1))
        slots.resumeTime?.let { resumeRow.addView(it, LinearLayout.LayoutParams(-2, -2)) }
        addView(resumeRow)
        addView(slots.progress)
        addView(slots.historyHeader)
        addView(slots.history)

        styleText(slots.metadata, 20f, palette.secondaryText, bold = false, maxLines = 1)
        styleText(slots.title, 52f, palette.primaryText, bold = true, maxLines = 2)
        slots.overview?.let { styleText(it, 21f, palette.secondaryText, bold = false, maxLines = 3) }
        slots.resumeLabel?.let { styleText(it, 20f, palette.primaryText, bold = false, maxLines = 1) }
        slots.resumeTime?.let { styleText(it, 20f, palette.secondaryText, bold = false, maxLines = 1) }
        slots.historyTitle?.let { styleText(it, 26f, palette.primaryText, bold = true, maxLines = 1) }
        (slots.play as? TextView)?.let { styleText(it, 24f, palette.primaryText, bold = true, maxLines = 1, center = true) }
        slots.foregroundPoster.visibility = View.GONE
    }

    fun render(state: HomeThemeState) {
        val visible = if (state.hasHistory) View.VISIBLE else View.GONE
        slots.artwork.visibility = visible
        scrim.visibility = visible
        slots.metadata.visibility = visible
        slots.title.visibility = visible
        slots.overview?.visibility = if (state.hasHistory && !slots.overview.text.isNullOrBlank()) View.VISIBLE else View.GONE
        actions.visibility = View.GONE
        resumeRow.visibility = visible
        slots.progress.visibility = if (state.hasHistory && slots.progress.visibility == View.VISIBLE) View.VISIBLE else View.GONE
        slots.historyHeader.visibility = visible
        slots.history.visibility = visible
        // 无 backdrop 时 Hero 已用 poster 做全屏回退，不再叠右侧前景海报，避免和轮播打架。
        slots.foregroundPoster.visibility = View.GONE
        requestLayout()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        val height = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(width, height)

        measureExact(slots.artwork, width, height)
        measureExact(scrim, width, height)
        measureExact(slots.foregroundPoster, px(220), px(330))

        val infoWidth = (width * 0.44f).roundToInt().coerceAtLeast(px(420))
        measureAtMost(slots.metadata, infoWidth, px(36))
        measureAtMost(slots.title, infoWidth, px(132))
        slots.overview?.let { measureAtMost(it, infoWidth, px(96)) }
        measureExact(actions, px(228), px(58))
        measureAtMost(resumeRow, infoWidth, px(34))
        measureExact(slots.progress, px(520).coerceAtMost(infoWidth), px(8))
        measureExact(slots.historyHeader, width - px(180), px(40))

        val railHeight = px(410).coerceAtMost((height * 0.47f).roundToInt()).coerceAtLeast(px(220))
        measureExact(slots.history, width, railHeight)
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val height = bottom - top
        place(slots.artwork, 0, 0)
        place(scrim, 0, 0)
        place(slots.foregroundPoster, width - px(330), px(180))

        val x = px(92)
        var y = px(176)
        place(slots.metadata, x, y); y += slots.metadata.measuredHeight + px(10)
        place(slots.title, x, y); y += slots.title.measuredHeight + px(14)
        slots.overview?.let {
            if (it.visibility == View.VISIBLE) {
                place(it, x, y)
                y += it.measuredHeight + px(22)
            }
        }
        if (actions.visibility == View.VISIBLE) {
            place(actions, x, y)
            y += actions.measuredHeight + px(18)
        }
        place(resumeRow, x, y); y += resumeRow.measuredHeight + px(10)
        place(slots.progress, x, y)

        val railY = height - slots.history.measuredHeight - px(24)
        place(slots.historyHeader, x, railY - px(48))
        place(slots.history, 0, railY)
    }

    private fun px(reference: Number): Int =
        (reference.toFloat() * scale).roundToInt().coerceAtLeast(1)

    private fun styleText(
        view: TextView,
        referencePx: Float,
        color: Int,
        bold: Boolean,
        maxLines: Int,
        center: Boolean = false,
    ) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, referencePx * scale)
        view.setTextColor(color)
        view.typeface = if (bold) Typeface.create(Typeface.DEFAULT, Typeface.BOLD) else Typeface.DEFAULT
        view.maxLines = maxLines
        view.ellipsize = TextUtils.TruncateAt.END
        view.includeFontPadding = false
        if (center) view.gravity = Gravity.CENTER
        if (view === slots.overview) view.setLineSpacing(px(5).toFloat(), 1f)
    }

    private fun measureExact(view: View, width: Int, height: Int) {
        view.measure(
            MeasureSpec.makeMeasureSpec(width.coerceAtLeast(1), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1), MeasureSpec.EXACTLY),
        )
    }

    private fun measureAtMost(view: View, width: Int, height: Int) {
        view.measure(
            MeasureSpec.makeMeasureSpec(width.coerceAtLeast(1), MeasureSpec.AT_MOST),
            MeasureSpec.makeMeasureSpec(height.coerceAtLeast(1), MeasureSpec.AT_MOST),
        )
    }

    private fun place(view: View, x: Int, y: Int) {
        view.layout(x, y, x + view.measuredWidth, y + view.measuredHeight)
    }
}

private class CoverFlowScrim(context: Context) : View(context) {
    private val paint = Paint()

    init {
        isFocusable = false
        isClickable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        paint.shader = LinearGradient(
            0f, 0f, w, 0f,
            intArrayOf(
                Color.argb(238, 5, 5, 7),
                Color.argb(205, 5, 5, 7),
                Color.argb(105, 5, 5, 7),
                Color.argb(18, 5, 5, 7),
            ),
            floatArrayOf(0f, 0.30f, 0.56f, 0.82f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)

        paint.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(
                Color.argb(150, 5, 5, 7),
                Color.TRANSPARENT,
                Color.TRANSPARENT,
                Color.argb(185, 5, 5, 7),
                Color.argb(245, 5, 5, 7),
            ),
            floatArrayOf(0f, 0.20f, 0.52f, 0.78f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, w, h, paint)
    }
}
