package de.dsadm.klartext.ui.common

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import de.dsadm.klartext.R

private const val GEMMA_TERMS = "ai.google.dev/gemma/terms"

/** The consent text for a Gemma download, with the terms address as a tappable link. */
@Composable
fun GemmaConsentText(size: String) {
    val text = stringResource(R.string.labor_consent_text, size)
    val at = text.indexOf(GEMMA_TERMS)
    if (at < 0) {
        Text(text)
        return
    }
    val linkStyle = TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline))
    Text(
        buildAnnotatedString {
            append(text.substring(0, at))
            withLink(LinkAnnotation.Url("https://$GEMMA_TERMS", linkStyle)) { append(GEMMA_TERMS) }
            append(text.substring(at + GEMMA_TERMS.length))
        },
    )
}
