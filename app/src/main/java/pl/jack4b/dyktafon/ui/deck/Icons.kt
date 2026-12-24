package pl.jack4b.dyktafon.ui.deck

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Własny mały zestaw ikon: symbole z klawiszy magnetofonu i kilka liniowych. */
object Icons {
    val Play = solid("M7 4l13 8-13 8z")
    val Pause = solid("M6 4h4v16H6zM14 4h4v16h-4z")
    val Stop = solid("M5 5h14v14H5z")
    val Rewind = solid("M12 5v14L2 12zM22 5v14l-10-7z")
    val Forward = solid("M12 5v14l10-7zM2 5v14l10-7z")
    val Record = solid("M12 4.5a7.5 7.5 0 1 0 0 15a7.5 7.5 0 1 0 0-15z")
    val More = solid("M5 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4zM12 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4zM19 10a2 2 0 1 0 0 4a2 2 0 1 0 0-4z")
    val Back = line("M15 4l-8 8 8 8")
    val Search = line("M10.5 4.5a6 6 0 1 0 0 12a6 6 0 1 0 0-12zM15 15l5.5 5.5")
    val Settings = line("M4 7h9M17 7h3M4 17h3M11 17h9M15 4.8a2.200 2.200 0 1 0 0 4.400a2.200 2.200 0 1 0 0-4.400zM9 14.800a2.200 2.200 0 1 0 0 4.400a2.200 2.200 0 1 0 0-4.400z")
    val Flag = line("M6 21V4h12l-3 4.5L18 13H6")
    val Check = line("M5 12l5 5 9-10")
    val Close = line("M5 5l14 14M19 5L5 19")
    val Clock = line("M12 3.500a8.500 8.500 0 1 0 0 17a8.500 8.500 0 1 0 0-17zM12 7v5l3.500 2")

    val Palette = line("M12 3.500a8.500 8.500 0 1 0 0 17c1.500 0 2-1 1.500-2.200c-.600-1.500.300-2.800 1.900-2.800h2.100a3 3 0 0 0 3-3c0-5-3.800-9-8.500-9zM8 10v.100M12 7.500v.100M16 10v.100")
    val Swipe = line("M3.500 9h17M16.500 5l4 4l-4 4M20.500 16h-17M7.500 12.500l-4 3.500l4 3.500")
    val Mic = line("M12 3.500a3 3 0 0 0-3 3v5a3 3 0 0 0 6 0v-5a3 3 0 0 0-3-3zM5.500 11.500a6.500 6.500 0 0 0 13 0M12 18v3")
    val Box = line("M4 8h16v12H4zM6 4h12l2 4H4zM9.500 12h5")
    val Folder = line("M3.500 19V5.500h6l2 2.500h9V19z")
    val Update = line("M12 4v11M7.500 10.500L12 15l4.500-4.500M5 20h14")
    val Trash = line("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13M10 11v5M14 11v5")
    val Move = line("M4 12h14M13 6l6 6-6 6")
    val Moon = line("M19.500 14.500A8 8 0 1 1 9.500 4.500a6.500 6.500 0 0 0 10 10z")
    val Text = line("M4 6h16M4 11h16M4 16h9")
    val Share = line("M12 15V4M7.500 8.500L12 4l4.500 4.500M5 13v7h14v-7")

    private fun solid(path: String) = build(path) { data ->
        addPath(PathParser().parsePathString(data).toNodes(), fill = SolidColor(Color.White))
    }

    private fun line(path: String) = build(path) { data ->
        addPath(
            PathParser().parsePathString(data).toNodes(),
            stroke = SolidColor(Color.White), strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
        )
    }

    private fun build(path: String, block: ImageVector.Builder.(String) -> Unit) =
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .apply { block(path) }.build()
}
