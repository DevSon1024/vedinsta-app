package com.devson.vedinsta.ui.screen.postview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Tag
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.devson.vedinsta.database.DownloadedPost
import com.devson.vedinsta.ui.safeCombinedClickable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class CaptionSpanType {
    USERNAME,
    HASHTAG,
    URL
}

data class CaptionClickableSpan(
    val id: Int,
    val type: CaptionSpanType,
    val rawText: String,
    val cleanValue: String,
    val targetUrl: String,
    val start: Int,
    val end: Int
)

private val CAPTION_TOKEN_REGEX = Regex(
    """(https?://[^\s]+)|(@[a-zA-Z0-9._]+)|(#[a-zA-Z0-9_\u0080-\uFFFF]+)"""
)

fun parseCaptionSpans(text: String): List<CaptionClickableSpan> {
    if (text.isEmpty()) return emptyList()
    val list = mutableListOf<CaptionClickableSpan>()
    var idCounter = 0

    CAPTION_TOKEN_REGEX.findAll(text).forEach { match ->
        val raw = match.value
        val start = match.range.first

        when {
            raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true) -> {
                val cleanUrl = raw.trimEnd('.', ',', '!', '?', ':', ';', ')', ']', '}', '"', '\'')
                if (cleanUrl.isNotEmpty()) {
                    list.add(
                        CaptionClickableSpan(
                            id = idCounter++,
                            type = CaptionSpanType.URL,
                            rawText = cleanUrl,
                            cleanValue = cleanUrl,
                            targetUrl = cleanUrl,
                            start = start,
                            end = start + cleanUrl.length
                        )
                    )
                }
            }
            raw.startsWith("@") -> {
                val cleanRaw = raw.trimEnd('.', ',', '!', '?', ':', ';', ')', ']', '}', '"', '\'')
                val username = cleanRaw.removePrefix("@")
                if (username.isNotEmpty()) {
                    list.add(
                        CaptionClickableSpan(
                            id = idCounter++,
                            type = CaptionSpanType.USERNAME,
                            rawText = cleanRaw,
                            cleanValue = username,
                            targetUrl = "https://instagram.com/$username",
                            start = start,
                            end = start + cleanRaw.length
                        )
                    )
                }
            }
            raw.startsWith("#") -> {
                val cleanRaw = raw.trimEnd('.', ',', '!', '?', ':', ';', ')', ']', '}', '"', '\'')
                val hashtag = cleanRaw.removePrefix("#")
                if (hashtag.isNotEmpty()) {
                    list.add(
                        CaptionClickableSpan(
                            id = idCounter++,
                            type = CaptionSpanType.HASHTAG,
                            rawText = cleanRaw,
                            cleanValue = hashtag,
                            targetUrl = "https://instagram.com/explore/tags/$hashtag/",
                            start = start,
                            end = start + cleanRaw.length
                        )
                    )
                }
            }
        }
    }
    return list
}

fun buildClickableCaptionAnnotatedString(
    caption: String,
    spans: List<CaptionClickableSpan>,
    linkColor: Color
): AnnotatedString {
    return buildAnnotatedString {
        var cursor = 0
        for (span in spans) {
            if (span.start > cursor) {
                append(caption.substring(cursor, span.start))
            }
            if (span.end > span.start && span.end <= caption.length) {
                pushStringAnnotation(tag = "CAPTION_LINK_ID", annotation = span.id.toString())
                withStyle(
                    SpanStyle(
                        color = linkColor,
                        fontWeight = FontWeight.SemiBold
                    )
                ) {
                    append(caption.substring(span.start, span.end))
                }
                pop()
                cursor = span.end
            }
        }
        if (cursor < caption.length) {
            append(caption.substring(cursor))
        }
    }
}

fun buildPreviewAnnotatedString(
    username: String,
    caption: String,
    primaryColor: Color
): AnnotatedString {
    return buildAnnotatedString {
        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = primaryColor)) {
            append("@$username")
        }
        if (caption.isNotEmpty()) {
            append(" ")
            val spans = parseCaptionSpans(caption)
            var cursor = 0
            for (span in spans) {
                if (span.start > cursor) {
                    append(caption.substring(cursor, span.start))
                }
                if (span.end > span.start && span.end <= caption.length) {
                    withStyle(
                        SpanStyle(
                            color = primaryColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    ) {
                        append(caption.substring(span.start, span.end))
                    }
                    cursor = span.end
                }
            }
            if (cursor < caption.length) {
                append(caption.substring(cursor))
            }
        }
    }
}

fun openEndpointOrBrowser(context: Context, url: String) {
    try {
        val uri = Uri.parse(url)
        val isInstagramUrl = url.contains("instagram.com", ignoreCase = true)
        if (isInstagramUrl) {
            val appIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                setPackage("com.instagram.android")
            }
            try {
                context.startActivity(appIntent)
                return
            } catch (_: Exception) {
            }
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
    } catch (_: Exception) {
        Toast.makeText(context, "Could not open link", Toast.LENGTH_SHORT).show()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PostCaptionSheet(
    post: DownloadedPost,
    hashtags: List<String>,
    sheetState: SheetState,
    scope: CoroutineScope,
    onDismiss: () -> Unit,
    onSelectSpanForDialog: (CaptionClickableSpan) -> Unit
) {
    val context = LocalContext.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Post Caption",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row {
                    if (!post.caption.isNullOrEmpty()) {
                        IconButton(onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val clip = ClipData.newPlainText("post_caption", post.caption)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Description copied to clipboard", Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Copy Description",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    IconButton(onClick = {
                        scope.launch {
                            sheetState.hide()
                            onDismiss()
                        }
                    }) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 20.dp, vertical = 16.dp)
            ) {
                if (post.caption.isNullOrEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "No description provided.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    ClickableCaptionText(
                        caption = post.caption.orEmpty(),
                        onSpanClick = { span ->
                            openEndpointOrBrowser(context, span.targetUrl)
                        },
                        onSpanLongPress = onSelectSpanForDialog
                    )

                    if (hashtags.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(20.dp))
                        Text(
                            text = "Hashtags (${hashtags.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(8.dp))

                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            items(hashtags) { tag ->
                                val cleanTag = tag.removePrefix("#").trimEnd('.', ',', '!', '?', ':', ';')
                                val endpointUrl = "https://instagram.com/explore/tags/$cleanTag/"
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier.safeCombinedClickable(
                                        onLongClick = {
                                            onSelectSpanForDialog(
                                                CaptionClickableSpan(
                                                    id = -1,
                                                    type = CaptionSpanType.HASHTAG,
                                                    rawText = tag,
                                                    cleanValue = cleanTag,
                                                    targetUrl = endpointUrl,
                                                    start = 0,
                                                    end = 0
                                                )
                                            )
                                        },
                                        onClick = {
                                            openEndpointOrBrowser(context, endpointUrl)
                                        }
                                    )
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Tag,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = tag,
                                            fontWeight = FontWeight.SemiBold,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = ClipData.newPlainText("hashtags", hashtags.joinToString(" "))
                                clipboard.setPrimaryClip(clip)
                                Toast.makeText(context, "All hashtags copied", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Copy All Hashtags")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ClickableCaptionText(
    caption: String,
    onSpanClick: (CaptionClickableSpan) -> Unit,
    onSpanLongPress: (CaptionClickableSpan) -> Unit,
    modifier: Modifier = Modifier
) {
    val linkColor = MaterialTheme.colorScheme.primary
    val spans = remember(caption) { parseCaptionSpans(caption) }
    val annotatedString = remember(caption, linkColor) {
        buildClickableCaptionAnnotatedString(caption, spans, linkColor)
    }
    var textLayoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }
    val haptic = LocalHapticFeedback.current

    Text(
        text = annotatedString,
        style = MaterialTheme.typography.bodyLarge,
        lineHeight = 24.sp,
        color = MaterialTheme.colorScheme.onSurface,
        onTextLayout = { textLayoutResult = it },
        modifier = modifier
            .fillMaxWidth()
            .pointerInput(annotatedString, spans) {
                detectTapGestures(
                    onTap = { offset ->
                        textLayoutResult?.let { layout ->
                            val position = layout.getOffsetForPosition(offset)
                            val line = layout.getLineForOffset(position)
                            val lineLeft = layout.getLineLeft(line)
                            val lineRight = layout.getLineRight(line)
                            if (offset.x in lineLeft..lineRight) {
                                val annotations = annotatedString.getStringAnnotations(
                                    tag = "CAPTION_LINK_ID",
                                    start = position,
                                    end = position
                                )
                                annotations.firstOrNull()?.let { ann ->
                                    val spanId = ann.item.toIntOrNull()
                                    val span = spans.firstOrNull { it.id == spanId }
                                    if (span != null) {
                                        onSpanClick(span)
                                    }
                                }
                            }
                        }
                    },
                    onLongPress = { offset ->
                        textLayoutResult?.let { layout ->
                            val position = layout.getOffsetForPosition(offset)
                            val line = layout.getLineForOffset(position)
                            val lineLeft = layout.getLineLeft(line)
                            val lineRight = layout.getLineRight(line)
                            if (offset.x in lineLeft..lineRight) {
                                val annotations = annotatedString.getStringAnnotations(
                                    tag = "CAPTION_LINK_ID",
                                    start = position,
                                    end = position
                                )
                                annotations.firstOrNull()?.let { ann ->
                                    val spanId = ann.item.toIntOrNull()
                                    val span = spans.firstOrNull { it.id == spanId }
                                    if (span != null) {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onSpanLongPress(span)
                                    }
                                }
                            }
                        }
                    }
                )
            }
    )
}

@Composable
fun CaptionSpanActionDialog(
    span: CaptionClickableSpan,
    onDismiss: () -> Unit,
    onCopyText: (label: String, text: String, successMsg: String) -> Unit,
    onOpenLink: (url: String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val icon = when (span.type) {
                    CaptionSpanType.HASHTAG -> Icons.Default.Tag
                    CaptionSpanType.USERNAME -> Icons.Default.Person
                    CaptionSpanType.URL -> Icons.Default.Link
                }
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Text(
                    text = span.rawText,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                when (span.type) {
                    CaptionSpanType.HASHTAG -> {
                        DialogActionItem(
                            icon = Icons.Default.ContentCopy,
                            title = "Copy hashtag endpoint URL",
                            subtitle = span.targetUrl,
                            onClick = {
                                onCopyText("hashtag_endpoint_url", span.targetUrl, "Hashtag endpoint URL copied")
                            }
                        )
                        DialogActionItem(
                            icon = Icons.Default.ContentCopy,
                            title = "Copy hashtag",
                            subtitle = span.rawText,
                            onClick = {
                                onCopyText("hashtag", span.rawText, "Hashtag copied")
                            }
                        )
                        DialogActionItem(
                            icon = Icons.AutoMirrored.Filled.Launch,
                            title = "Open in Instagram",
                            subtitle = span.targetUrl,
                            onClick = { onOpenLink(span.targetUrl) }
                        )
                    }
                    CaptionSpanType.USERNAME -> {
                        DialogActionItem(
                            icon = Icons.Default.ContentCopy,
                            title = "Copy username endpoint URL",
                            subtitle = span.targetUrl,
                            onClick = {
                                onCopyText("username_endpoint_url", span.targetUrl, "Username endpoint URL copied")
                            }
                        )
                        DialogActionItem(
                            icon = Icons.Default.ContentCopy,
                            title = "Copy username",
                            subtitle = span.rawText,
                            onClick = {
                                onCopyText("username", span.rawText, "Username copied")
                            }
                        )
                        DialogActionItem(
                            icon = Icons.AutoMirrored.Filled.Launch,
                            title = "Open in Instagram",
                            subtitle = span.targetUrl,
                            onClick = { onOpenLink(span.targetUrl) }
                        )
                    }
                    CaptionSpanType.URL -> {
                        DialogActionItem(
                            icon = Icons.Default.ContentCopy,
                            title = "Copy URL",
                            subtitle = span.targetUrl,
                            onClick = {
                                onCopyText("link_url", span.targetUrl, "URL copied")
                            }
                        )
                        DialogActionItem(
                            icon = Icons.AutoMirrored.Filled.Launch,
                            title = "Open Link",
                            subtitle = span.targetUrl,
                            onClick = { onOpenLink(span.targetUrl) }
                        )
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun DialogActionItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
