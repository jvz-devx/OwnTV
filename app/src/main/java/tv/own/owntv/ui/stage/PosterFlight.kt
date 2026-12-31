package tv.own.owntv.ui.stage

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.util.lerp
import coil3.BitmapImage
import coil3.compose.AsyncImagePainter
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max

/**
 * The poster of a card in a list, for the page of its title: what it shows, and where it is. Nothing is worked out before
 * somebody asks, so a list that scrolls does no more than before.
 */
@Stable
class PosterSpot {
    internal var place: LayoutCoordinates? = null

    /** The picture as the card shows it, and its address. Null while there is none. */
    internal var picture: Bitmap? = null
        private set
    internal var url: String? = null
        private set

    /** How many open flights use this spot; idle cards carry no extra fade layer or draw gate. */
    private var flights by mutableIntStateOf(0)
    internal val isFlying: Boolean get() = flights > 0

    /** It is in the air or on the page of its title, and not on the card. */
    internal var isAway by mutableStateOf(false)

    /** How much there is of the card itself. Without its picture it is only an empty plate, so it goes along. */
    internal var card by mutableFloatStateOf(1f)

    internal fun loaded(url: String?, state: AsyncImagePainter.State.Success) {
        this.url = url
        picture = (state.result.image as? BitmapImage)?.bitmap
    }

    internal fun lost() {
        picture = null
        url = null
    }

    internal fun enterFlight() { flights++ }

    internal fun leaveFlight() { if (flights > 0) flights-- }

    internal val placeModifier: Modifier = Modifier.onPlaced { place = it }

    internal val spotModifier: Modifier by lazy(LazyThreadSafetyMode.NONE) {
        placeModifier.drawWithContent { if (!isAway) drawContent() }
    }

    internal val cardModifier: Modifier by lazy(LazyThreadSafetyMode.NONE) {
        Modifier.graphicsLayer {
            alpha = card
            compositingStrategy = CompositingStrategy.ModulateAlpha
        }
    }
}

/** This is the picture of [spot]. */
internal fun Modifier.posterSpot(spot: PosterSpot): Modifier = then(if (spot.isFlying) spot.spotModifier else spot.placeModifier)

/** This is the card [spot] is on, with its title and the fill of the focus. */
internal fun Modifier.posterCard(spot: PosterSpot): Modifier = if (spot.isFlying) then(spot.cardModifier) else this

/** Where this is in the window, in pixels. Null when it is not on the screen any more. */
internal fun LayoutCoordinates.inWindow(): RectF? {
    val rect = RectF()
    return if (fillInWindow(rect)) rect else null
}

/** Writes this element's window bounds into [out] without allocating; false when detached or empty. */
internal fun LayoutCoordinates.fillInWindow(out: RectF): Boolean {
    if (!isAttached || size.width == 0 || size.height == 0) return false
    val start = localToWindow(Offset.Zero)
    val end = localToWindow(Offset(size.width.toFloat(), size.height.toFloat()))
    out.set(start.x, start.y, end.x, end.y)
    return true
}

/**
 * One poster on its way from the card to the page, or back. It is a view of its own over the page and only moves and grows:
 * the bitmap is the one that was on the card, so nothing is loaded or made for it.
 */
internal class PosterFlight(context: Context, private val spot: PosterSpot) {
    val view = FlyingPoster(context).apply { visibility = View.INVISIBLE }

    private val from = RectF()
    private val to = RectF()
    private val now = RectF()
    private var target: LayoutCoordinates? = null

    /** The poster is not on the card because of this flight. The same card can be opened again before this page is gone. */
    private var holdsCard = false
    private var holdsFlight = false

    /** Prepares the card's fade layer and draw gate before the flight starts. */
    fun prepare() {
        if (holdsFlight) return
        holdsFlight = true
        spot.enterFlight()
    }

    /** It is on its way. */
    var isUp = false
        private set

    /** How long it takes: a poster from the far side a little longer than its neighbor. */
    var ms = 0f
        private set

    /** From the card to [page]. False when there is no picture or no place, and then there is no flight. */
    fun toPage(page: LayoutCoordinates?): Boolean {
        val start = spot.place?.inWindow() ?: return false
        if (!begin(start, page)) return false
        ms = lerp(SHORTEST, LONGEST, (hypot(to.left - from.left, to.top - from.top) / view.resources.displayMetrics.widthPixels).coerceIn(0f, 1f))
        return true
    }

    /** From [page], or from where it is in the air, back to the card. */
    fun toCard(page: LayoutCoordinates?): Boolean {
        val start = if (isUp) RectF(now) else page?.inWindow() ?: return false
        if (!begin(start, spot.place)) return false
        ms = BACK
        return true
    }

    private fun begin(start: RectF, target: LayoutCoordinates?): Boolean {
        val picture = spot.picture?.takeUnless { it.isRecycled } ?: return false
        val end = target?.inWindow() ?: return false
        // Scrolled off the screen: nobody would see where it goes.
        val metrics = view.resources.displayMetrics
        if (end.bottom <= 0f || end.top >= metrics.heightPixels) return false
        this.target = target
        from.set(start)
        to.set(end)
        prepare()
        spot.isAway = true
        holdsCard = true
        isUp = true
        view.take(picture, from, to)
        at(0f)
        view.alpha = 1f
        view.visibility = View.VISIBLE
        return true
    }

    /** [share] of the way. The card can still move a little, so its place is asked again. */
    fun at(share: Float) {
        target?.fillInWindow(to)
        now.set(lerp(from.left, to.left, share), lerp(from.top, to.top, share), lerp(from.right, to.right, share), lerp(from.bottom, to.bottom, share))
        view.show(now)
    }

    /** [ms] after the start from the card: that is gone before the place where it was is noticed. */
    fun leaveCard(ms: Float) {
        spot.card = 1f - (ms / CARD).coerceIn(0f, 1f)
    }

    /** [ms] after the start from the page: the card is there again when the poster lands on it. */
    fun meetCard(ms: Float, before: Float) {
        if (!holdsCard) return
        spot.card = max(before, ((ms - this.ms + CARD_BACK) / CARD_BACK).coerceIn(0f, 1f))
    }

    /** How much of the card there is now. */
    val card: Float get() = spot.card

    /** Over the card, which has its picture again from the moment this is less than 1. */
    fun fade(alpha: Float) {
        if (alpha < 1f && holdsCard) spot.isAway = false
        view.alpha = alpha
    }

    /** The picture under it is there now. It goes in the next frame, so there is never one without a poster. */
    fun land() {
        if (!isUp) return
        isUp = false
        view.postOnAnimation { if (!isUp) view.visibility = View.INVISIBLE }
    }

    /** Over at once, with the picture on the card again. */
    fun drop() {
        isUp = false
        if (holdsCard) {
            holdsCard = false
            spot.isAway = false
            spot.card = 1f
        }
        if (holdsFlight) {
            holdsFlight = false
            spot.leaveFlight()
        }
        view.visibility = View.INVISIBLE
    }

    private companion object {
        const val SHORTEST = 280f
        const val LONGEST = 380f
        const val BACK = 240f
        const val CARD = 70f
        const val CARD_BACK = 110f
    }
}

/** As large as the largest it gets. It is moved and made smaller by the graphics chip, and only its own part of the screen is drawn again. */
internal class FlyingPoster(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val fit = Matrix()
    private var picture: Bitmap? = null
    private var across = 0f
    private var high = 1f

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        pivotX = 0f
        pivotY = 0f
    }

    // It is placed by what is measured in the window, also where the text runs from right to left.
    @SuppressLint("RtlHardcoded")
    fun take(picture: Bitmap, from: RectF, to: RectF) {
        this.picture = picture
        paint.shader = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        high = max(from.height(), to.height())
        val wide = max(from.width() * high / from.height(), to.width() * high / to.height())
        layoutParams = FrameLayout.LayoutParams(ceil(wide).toInt(), ceil(high).toInt(), Gravity.TOP or Gravity.LEFT)
    }

    /** At [place] in the window. */
    fun show(place: RectF) {
        val scale = place.height() / high
        translationX = place.left
        translationY = place.top
        scaleX = scale
        scaleY = scale
        across = place.width() / scale
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val picture = picture ?: return
        // The card is a little wider in shape than the page, so what is cut off changes on the way.
        val zoom = max(across / picture.width, high / picture.height)
        fit.setScale(zoom, zoom)
        fit.postTranslate((across - picture.width * zoom) / 2, (high - picture.height * zoom) / 2)
        paint.shader?.setLocalMatrix(fit)
        // The same corner on the screen however small it is.
        val corner = StageCorner * resources.displayMetrics.widthPixels / DESIGN_WIDTH / scaleX
        canvas.drawRoundRect(0f, 0f, across, high, corner, corner, paint)
    }

    private companion object {
        /** That of a poster, in design pixels. */
        const val StageCorner = 10f
        const val DESIGN_WIDTH = 1920f
    }
}
