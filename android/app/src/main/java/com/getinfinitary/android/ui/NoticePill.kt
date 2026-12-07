package com.getinfinitary.android.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.getinfinitary.android.R
import com.getinfinitary.android.net.CardNotice
import com.getinfinitary.android.net.NoticeKind
import kotlinx.coroutines.delay

/** How long a reply's notice stays before it leaves on its own, as the iPhone's does; a new card's stays until read. */
const val REPLY_NOTICE_MS = 5_000L

/**
 * The in-app notice (docs/ios.md, "Talk and tasks", the in-app notice): while Infinitary is on screen, a new card or an
 * answered reply on the computer shown puts a quiet pill under the top bar, New card or Reply and the card's title. A tap
 * opens the card on Home and the cross dismisses it.
 */
@Composable
fun NoticePill(notice: CardNotice, onOpen: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val palette = LocalPalette.current
    val kind = stringResource(if (notice.kind == NoticeKind.Reply) R.string.phoneNoticeReply else R.string.phoneNoticeNewCard)
    val label = words(R.string.phoneNoticeLabel, "kind" to kind, "title" to notice.name)
    LaunchedEffect(notice) { if (notice.kind == NoticeKind.Reply) { delay(REPLY_NOTICE_MS); onDismiss() } }
    val shape = RoundedCornerShape(DesignTokens.cardRadius)
    Row(
        modifier.fillMaxWidth().padding(horizontal = DesignTokens.space4, vertical = DesignTokens.space2).clip(shape)
            .background(palette.surface).border(1.dp, palette.line, shape).heightIn(min = 48.dp)
            .clickable(onClick = onOpen).semantics { contentDescription = label }.padding(start = DesignTokens.space4),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(DesignTokens.space2),
    ) {
        Micro(kind, color = palette.accent)
        Text(notice.name, style = Type.callout, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        IconButton(onDismiss) { Icon(Icons.close, stringResource(R.string.phoneNoticeDismiss), Modifier.size(18.dp), tint = palette.secondary) }
    }
}
