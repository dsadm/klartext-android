package de.dsadm.klartext.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Eigene Strich-Icons im Stil des Logos (runde Enden), ohne die große Icon-Bibliothek. */
object KlartextIcons {
    val Mikrofon: ImageVector by lazy {
        strokeIcon("Mikrofon") {
            // Kapsel
            moveTo(12f, 3f); curveTo(10.3f, 3f, 9f, 4.3f, 9f, 6f); verticalLineTo(12f)
            curveTo(9f, 13.7f, 10.3f, 15f, 12f, 15f); curveTo(13.7f, 15f, 15f, 13.7f, 15f, 12f)
            verticalLineTo(6f); curveTo(15f, 4.3f, 13.7f, 3f, 12f, 3f); close()
            // Bügel und Fuß
            moveTo(5.5f, 11.5f); curveTo(5.5f, 15.1f, 8.4f, 18f, 12f, 18f); curveTo(15.6f, 18f, 18.5f, 15.1f, 18.5f, 11.5f)
            moveTo(12f, 18f); verticalLineTo(21f)
        }
    }

    val Stopp: ImageVector by lazy {
        ImageVector.Builder("Stopp", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(8f, 7f); horizontalLineTo(16f); curveTo(16.6f, 7f, 17f, 7.4f, 17f, 8f); verticalLineTo(16f)
                curveTo(17f, 16.6f, 16.6f, 17f, 16f, 17f); horizontalLineTo(8f); curveTo(7.4f, 17f, 7f, 16.6f, 7f, 16f)
                verticalLineTo(8f); curveTo(7f, 7.4f, 7.4f, 7f, 8f, 7f); close()
            }
        }.build()
    }

    val Loeschen: ImageVector by lazy {
        strokeIcon("Löschen") {
            moveTo(9f, 5f); horizontalLineTo(20f); curveTo(20.6f, 5f, 21f, 5.4f, 21f, 6f); verticalLineTo(18f)
            curveTo(21f, 18.6f, 20.6f, 19f, 20f, 19f); horizontalLineTo(9f); lineTo(3f, 12f); close()
            moveTo(11.5f, 9.5f); lineTo(16.5f, 14.5f)
            moveTo(16.5f, 9.5f); lineTo(11.5f, 14.5f)
        }
    }

    val Entfernen: ImageVector by lazy {
        strokeIcon("Entfernen") {
            moveTo(6f, 6f); lineTo(18f, 18f)
            moveTo(18f, 6f); lineTo(6f, 18f)
        }
    }

    val Plus: ImageVector by lazy {
        strokeIcon("Plus") {
            moveTo(12f, 5f); verticalLineTo(19f)
            moveTo(5f, 12f); horizontalLineTo(19f)
        }
    }

    val Weiter: ImageVector by lazy {
        strokeIcon("Weiter") {
            moveTo(9f, 6f); lineTo(15f, 12f); lineTo(9f, 18f)
        }
    }

    private fun strokeIcon(name: String, block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
                pathBuilder = block,
            )
        }.build()
}
