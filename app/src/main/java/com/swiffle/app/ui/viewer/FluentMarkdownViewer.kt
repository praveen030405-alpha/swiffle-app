package com.swiffle.app.ui.viewer

import com.swiffle.app.ui.canvas.ReaderChromeColors
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed class MarkdownBlock {
    data class Header(val level: Int, val text: String) : MarkdownBlock()
    data class Paragraph(val text: String) : MarkdownBlock()
    data class CodeBlock(val code: String, val lang: String = "") : MarkdownBlock()
    data class BulletItem(val text: String) : MarkdownBlock()
    data class Table(val headers: List<String>, val rows: List<List<String>>) : MarkdownBlock()
    object Divider : MarkdownBlock()
}

/**
 * Windows 11 Fluent In-App Markdown Viewer (.md, .markdown).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FluentMarkdownViewer(
    uri: Uri,
    fileName: String,
    onBack: () -> Unit,
    onShare: () -> Unit
) {
    val context = LocalContext.current
    val isDark = com.swiffle.app.theme.ThemeManager.isDarkThemeActive()

    var blocks by remember { mutableStateOf<List<MarkdownBlock>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val bgPrimary = if (isDark) Color(0xFF0F0F0F) else Color(0xFFF9F9F9)
    val cardBg = if (isDark) Color(0xFF181818) else Color(0xFFFFFFFF)
    val strokeColor = if (isDark) Color(0x33FFFFFF) else Color(0x1A000000)
    val textPrimary = if (isDark) Color(0xFFFFFFFF) else Color(0xFF1E1E1E)
    val textMuted = if (isDark) Color(0xFF8A8886) else Color(0xFF605E5C)
    val readerAccent = ReaderChromeColors.foreground(isDark)
    val documentDecoration = Color(0xFF744DA9)
    val codeBg = if (isDark) Color(0xFF121212) else Color(0xFFEFEFEF)

    LaunchedEffect(uri) {
        isLoading = true
        errorMsg = null
        withContext(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: error("Cannot open markdown stream")
                val text = inputStream.bufferedReader().use { it.readText() }
                val parsed = parseMarkdown(text)
                withContext(Dispatchers.Main) {
                    blocks = parsed
                    isLoading = false
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    errorMsg = e.localizedMessage ?: "Failed to read Markdown file"
                    isLoading = false
                }
            }
        }
    }

    Column(modifier = Modifier.fillMaxSize().background(bgPrimary)) {
        TopAppBar(
            title = {
                Column {
                    Text(
                        text = fileName,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        color = textPrimary
                    )
                    Text(
                        text = "Markdown Document",
                        fontSize = 11.sp,
                        color = readerAccent,
                        fontWeight = FontWeight.Medium
                    )
                }
            },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = textPrimary
                    )
                }
            },
            actions = {
                IconButton(onClick = onShare) {
                    Icon(
                        imageVector = Icons.Filled.Share,
                        contentDescription = "Share",
                        tint = textPrimary
                    )
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = if (isDark) Color(0xFF181818) else Color(0xFFFFFFFF)
            )
        )

        if (isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = readerAccent, strokeWidth = 3.dp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(text = "Parsing Markdown…", fontSize = 13.sp, color = textMuted)
                }
            }
        } else if (errorMsg != null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "Error: $errorMsg",
                    fontSize = 14.sp,
                    color = Color.Red,
                    modifier = Modifier.padding(24.dp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .background(cardBg)
                    .testTag("markdown_reading_surface"),
                contentPadding = PaddingValues(start = 12.dp, top = 10.dp, end = 12.dp, bottom = 24.dp)
            ) {
                items(blocks, contentType = { it::class }) { block ->
                    when (block) {
                        is MarkdownBlock.Header -> {
                            val fontSize = when (block.level) {
                                1 -> 22.sp
                                2 -> 19.sp
                                3 -> 17.sp
                                else -> 15.sp
                            }
                            Text(
                                text = block.text,
                                fontSize = fontSize,
                                fontWeight = FontWeight.Bold,
                                color = textPrimary,
                                modifier = Modifier.padding(top = 12.dp, bottom = 6.dp)
                            )
                        }
                        is MarkdownBlock.Paragraph -> Text(
                            text = block.text,
                            fontSize = 14.sp,
                            color = textPrimary,
                            lineHeight = 22.sp,
                            modifier = Modifier.padding(vertical = 4.dp)
                        )
                        is MarkdownBlock.BulletItem -> Row(modifier = Modifier.padding(vertical = 3.dp)) {
                            Text(text = "•", color = documentDecoration, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = block.text, fontSize = 14.sp, color = textPrimary)
                        }
                        is MarkdownBlock.CodeBlock -> Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(codeBg)
                                .border(1.dp, strokeColor, RoundedCornerShape(6.dp))
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = block.code,
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace,
                                color = textPrimary,
                                softWrap = false
                            )
                        }
                        is MarkdownBlock.Table -> BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                        ) {
                            val columns = maxOf(block.headers.size, block.rows.maxOfOrNull { it.size } ?: 0, 1)
                            val cellWidth = (maxWidth / columns).coerceAtLeast(92.dp)
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, strokeColor, RoundedCornerShape(4.dp))
                                    .horizontalScroll(rememberScrollState())
                            ) {
                                (listOf(block.headers) + block.rows).forEachIndexed { rowIndex, row ->
                                    val isHeader = rowIndex == 0
                                    Row(
                                        modifier = Modifier
                                            .background(if (isHeader) documentDecoration.copy(alpha = 0.12f) else Color.Transparent)
                                            .border(0.5.dp, strokeColor)
                                    ) {
                                        repeat(columns) { column ->
                                            Text(
                                                text = row.getOrElse(column) { "" },
                                                fontSize = if (isHeader) 12.sp else 11.sp,
                                                fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                                                color = textPrimary,
                                                modifier = Modifier.width(cellWidth).padding(8.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        MarkdownBlock.Divider -> Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)
                                .height(1.dp).background(strokeColor)
                        )
                    }
                }
            }
        }
    }
}

private fun parseMarkdown(rawText: String): List<MarkdownBlock> {
    val lines = rawText.lines()
    val blocks = mutableListOf<MarkdownBlock>()

    var inCodeBlock = false
    var codeBuffer = StringBuilder()
    var codeLang = ""

    var lineIndex = 0
    while (lineIndex < lines.size) {
        val line = lines[lineIndex++]
        val trimmed = line.trim()

        if (trimmed.startsWith("```")) {
            if (inCodeBlock) {
                blocks.add(MarkdownBlock.CodeBlock(code = codeBuffer.toString().trimEnd(), lang = codeLang))
                codeBuffer = StringBuilder()
                inCodeBlock = false
            } else {
                inCodeBlock = true
                codeLang = trimmed.removePrefix("```").trim()
            }
            continue
        }

        if (inCodeBlock) {
            codeBuffer.append(line).append("\n")
            continue
        }

        // A pipe alone is prose; only a matching separator row introduces a table.
        val headers = markdownTableCells(line)
        val separator = lines.getOrNull(lineIndex)?.let(::markdownTableCells)
        if (headers != null && separator != null && separator.size == headers.size &&
            separator.all { markdownTableSeparator.matches(it) }
        ) {
            lineIndex++ // Skip the separator.
            val rows = mutableListOf<List<String>>()
            while (lineIndex < lines.size) {
                val row = markdownTableCells(lines[lineIndex]) ?: break
                rows.add(row)
                lineIndex++
            }
            blocks.add(MarkdownBlock.Table(headers, rows))
            continue
        }

        when {
            trimmed.startsWith("### ") -> blocks.add(MarkdownBlock.Header(3, trimmed.removePrefix("### ").trim()))
            trimmed.startsWith("## ") -> blocks.add(MarkdownBlock.Header(2, trimmed.removePrefix("## ").trim()))
            trimmed.startsWith("# ") -> blocks.add(MarkdownBlock.Header(1, trimmed.removePrefix("# ").trim()))
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                blocks.add(MarkdownBlock.BulletItem(trimmed.substring(2).trim()))
            }
            trimmed == "---" || trimmed == "***" -> blocks.add(MarkdownBlock.Divider)
            trimmed.isNotBlank() -> blocks.add(MarkdownBlock.Paragraph(line))
        }
    }

    if (inCodeBlock && codeBuffer.isNotEmpty()) {
        blocks.add(MarkdownBlock.CodeBlock(code = codeBuffer.toString().trimEnd(), lang = codeLang))
    }

    return blocks
}

private val markdownTableSeparator = Regex(":?-+:?")

private fun markdownTableCells(line: String): List<String>? {
    val text = line.trim()
    val cells = mutableListOf<String>()
    val cell = StringBuilder()
    var index = 0
    var hasDelimiter = false
    var trailingDelimiter = false
    while (index < text.length) {
        val char = text[index++]
        trailingDelimiter = false
        if (char == '\\' && text.getOrNull(index) in listOf('|', '\\')) {
            val escaped = text[index++]
            if (escaped == '\\') cell.append('\\')
            cell.append(escaped)
        } else if (char == '|') {
            hasDelimiter = true
            trailingDelimiter = true
            if (index > 1) cells.add(cell.toString().trim())
            cell.clear()
        } else {
            cell.append(char)
        }
    }
    if (!hasDelimiter) return null
    if (!trailingDelimiter) cells.add(cell.toString().trim())
    return cells.takeIf { it.isNotEmpty() }
}
