package com.clipverse.app.feature.shorts

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.clipverse.app.core.find.Tags
import com.clipverse.app.data.model.ShortVideo

/** a text whose hashtags can be tapped */
fun withTags(text: String, onTag: ((String) -> Unit)?, look: SpanStyle = SpanStyle(color = Color(0xFFF3B6EF), fontWeight = FontWeight.Bold)): AnnotatedString = buildAnnotatedString {
    var at = 0
    for ((r, tag) in Tags.places(text)) {
        append(text.substring(at, r.first)); val t = text.substring(r)
        if (onTag == null) { pushStyle(look); append(t); pop() } else withLink(LinkAnnotation.Clickable("tag:$tag", TextLinkStyles(look)) { onTag(tag) }) { append(t) }
        at = r.last + 1
    }
    append(text.substring(at))
}

/** Title and words under a video: two lines, a tap opens all of it, a tap on a hashtag opens its page. */
@Composable
fun VideoWords(v: ShortVideo, onTag: ((String) -> Unit)?, modifier: Modifier = Modifier, size: TextUnit = 14.sp, onOpen: (Boolean) -> Unit = {}) {
    val all = remember(v.id, v.title, v.caption) { val t = v.title.trim(); val c = v.caption.trim(); if (t.isEmpty() || t == c || c.startsWith(t)) c.ifEmpty { t } else if (c.isEmpty()) t else "$t\n$c" }
    if (all.isBlank()) return
    var open by remember(v.id) { mutableStateOf(false) }; var more by remember(v.id) { mutableStateOf(false) }
    val text = remember(all, onTag) { withTags(all, onTag) }
    Column(modifier.clickable(remember { MutableInteractionSource() }, null, enabled = more || open) { open = !open; onOpen(open) }) {
        Column(if (open) Modifier.heightIn(max = 260.dp).verticalScroll(rememberScrollState()) else Modifier) {
            Text(text, color = Color.White, fontSize = size, lineHeight = size * 1.32f, maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis, onTextLayout = { if (!open) more = it.hasVisualOverflow })
        }
        if (more || open) Text(if (open) "less" else "more", color = Color.White.copy(alpha = .75f), fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
    }
}
