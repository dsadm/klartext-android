package de.dsadm.klartext.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * Wortmarke „klartext“: Fredoka Bold, „klar“ mit Markergelb hinterlegt
 * (Ecken ~0,3 em, −3° gedreht), „text“ ohne Hintergrund.
 */
@Composable
fun Wordmark(
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 40.sp,
    textColor: Color = LocalContentColor.current,
) {
    val style = TextStyle(fontFamily = Fredoka, fontWeight = FontWeight.Bold, fontSize = fontSize)
    val em = with(LocalDensity.current) { fontSize.toDp() }
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = "klartext" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "klar",
            style = style,
            color = KlartextColors.Tinte,
            modifier = Modifier
                .rotate(-3f)
                .background(KlartextColors.Markergelb, RoundedCornerShape(em * 0.3f))
                .padding(horizontal = em * 0.12f),
        )
        Text(text = "text", style = style, color = textColor)
    }
}
