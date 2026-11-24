package app.kept.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * The grouped-list language used across Kept (Home, You, To-dos, Documents): white rounded groups, rows with a
 * tinted icon disc, a title, one line of live detail and a chevron. Every row opens a page.
 */

/** A page header: back arrow (when the page isn't a tab), a large title, one line of context, and one optional action. */
@Composable
fun PageHeader(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) { IconButton(onClick = onBack, modifier = Modifier.padding(end = 4.dp)) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Back") } }
        Column(Modifier.weight(1f)) {
            // Short titles get the large display style; longer ones wrap at headline size instead of being cut off.
            Text(title, style = if (title.length <= 12) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium, maxLines = 2)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = t.muted, maxLines = 2) }
        }
        action?.invoke()
    }
}

/** A labelled pill button for a page's one main action ("New note", "Add document"). */
@Composable
fun ActionPill(icon: ImageVector, label: String, onClick: () -> Unit) {
    val t = LocalTokens.current
    Row(Modifier.clip(RoundedCornerShape(50)).background(t.ink).clickable(onClickLabel = label, onClick = onClick)
        .padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = t.inkLabel, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
        Text(label, style = MaterialTheme.typography.labelLarge, color = t.inkLabel)
    }
}

@Composable
fun GroupTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = LocalTokens.current.muted, modifier = Modifier.padding(start = 4.dp, top = 22.dp, bottom = 8.dp))
}

@Composable
fun ListGroup(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth().softCard(LocalTokens.current).padding(horizontal = 16.dp, vertical = 4.dp), content = content)
}

/** One row: icon disc, title, detail, an optional count badge, and a chevron. */
@Composable
fun ListRow(icon: ImageVector, tint: Color, title: String, detail: String?, onClick: () -> Unit, badge: String? = null, last: Boolean = false,
            detailColor: Color? = null) {
    val t = LocalTokens.current
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = title, onClick = onClick).padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        IconDisc(icon, tint, 42.dp); Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = detailColor ?: t.muted, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
        badge?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = t.inkLabel,
                modifier = Modifier.padding(start = 8.dp).clip(RoundedCornerShape(50)).background(t.link).padding(horizontal = 9.dp, vertical = 3.dp))
        }
        Icon(Icons.Outlined.ChevronRight, null, tint = t.faint, modifier = Modifier.padding(start = 4.dp).size(20.dp))
    }
    if (!last) Box(Modifier.fillMaxWidth().padding(start = 56.dp).height(1.dp).background(t.line))
}
