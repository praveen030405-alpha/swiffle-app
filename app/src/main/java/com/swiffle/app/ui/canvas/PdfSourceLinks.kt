package com.swiffle.app.ui.canvas

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun PdfSourceLinks(sources: List<PdfAnswerSource>, onOpenSource: (PdfAnswerSource) -> Unit) {
    Column(Modifier.padding(vertical = 3.dp)) {
        if (sources.isEmpty()) {
            Text(
                "No PDF citation could be verified for this reply.",
                Modifier.testTag("pdf_source_unverified").padding(vertical = 5.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
        }
        sources.forEach { source ->
            TextButton(
                onClick = { onOpenSource(source) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("pdf_source_page_${source.page}")
            ) {
                Column {
                    Text("Open source on page ${source.page}")
                    if (source.quote.isNotBlank()) {
                        Text(
                            source.quote,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
