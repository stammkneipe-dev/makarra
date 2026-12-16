package dev.stammkneipe.makarra.ui.training

import android.content.Context
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Rect
import android.graphics.Region
import android.util.Xml
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.vector.PathParser
import dev.stammkneipe.makarra.model.Muscle
import org.xmlpull.v1.XmlPullParser
import kotlin.math.roundToInt

internal const val MAP_WIDTH = 420
internal const val MAP_HEIGHT = 440
private const val FIGURE = 200
private const val BACK = MAP_WIDTH - FIGURE
private const val HIT_SLOP_DP = 14

/** Both figures share one coordinate system with the tap regions. */
internal class BodyMapArt(
    context: Context,
) {
    val outline = Path()
    val shading = Path()
    val muscles = mutableMapOf<Muscle, Path>()
    private val targets: Map<Muscle, Region>

    init {
        context.assets.open("body-map.svg").use { stream ->
            val parser = Xml.newPullParser()
            parser.setInput(stream, "UTF-8")
            var origin = 0f
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType != XmlPullParser.START_TAG) continue
                if (parser.getAttributeValue(null, "id") == "back") origin = BACK.toFloat()
                if (parser.name == "path") addPair(parser, origin)
            }
        }
        val clip = Region(0, 0, MAP_WIDTH, MAP_HEIGHT)
        targets = muscles.mapValues { (_, path) -> Region().apply { setPath(path, clip) } }
    }

    private fun addPair(
        parser: XmlPullParser,
        origin: Float,
    ) {
        val data = parser.getAttributeValue(null, "d")
        val half = PathParser().parsePathString(data).toPath().asAndroidPath()
        val pair = Path()
        pair.addPath(half, origin, 0f)
        val mirror =
            Matrix().apply {
                setScale(-1f, 1f)
                postTranslate(origin + FIGURE, 0f)
            }
        pair.addPath(half, mirror)
        val id = parser.getAttributeValue(null, "data-muscle")
        val muscle = Muscle.entries.firstOrNull { it.wire == id }
        when {
            parser.getAttributeValue(null, "id") == "outline" -> {
                outline.addPath(pair)
                outline.addPath(pair, BACK.toFloat(), 0f)
            }
            muscle != null -> muscles.getOrPut(muscle) { Path() }.addPath(pair)
            else -> shading.addPath(pair)
        }
    }

    fun hit(
        point: Offset,
        unitsPerDp: Float,
    ): Muscle? {
        val x = point.x.roundToInt()
        val y = point.y.roundToInt()
        // A seam can resolve to the nearest contour. Blank areas stay inert.
        val intersection = Region()
        for (r in 0..(HIT_SLOP_DP * unitsPerDp).roundToInt()) {
            val box = Rect(x - r, y - r, x + r + 1, y + r + 1)
            for ((muscle, region) in targets) {
                if (intersection.op(box, region, Region.Op.INTERSECT)) return muscle
            }
        }
        return null
    }
}
