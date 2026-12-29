package com.wangzan101.mika.ui.components

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wangzan101.mika.R
import com.wangzan101.mika.ui.theme.MikaIcons
import com.wangzan101.mika.ui.theme.MikaTheme

/**
 * The page style for what older people and their family use themselves: words on plain ground. No cards, no lines, no icons
 * to tell apart; space alone separates the groups, and orange is left for the group's name, a switch, and what needs a hand.
 */
private object Airy {
    val Side = 24.dp
    val Page = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold)
    val Group = TextStyle(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    val Title = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium)
    val Hint = TextStyle(fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.Normal)
    val Value = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal)
}

@Composable
fun AiryPage(title: String, onBack: () -> Unit, scrollState: ScrollState = rememberScrollState(), content: @Composable ColumnScope.() -> Unit) {
    PageBackground {
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            Box(Modifier.padding(start = 12.dp, top = 4.dp)) { BarIconButton(MikaIcons.Back, stringResource(R.string.back), onBack) }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(scrollState).windowInsetsPadding(WindowInsets.navigationBars)) {
                Text(title, Modifier.padding(horizontal = Airy.Side).padding(top = 8.dp).semantics { heading() }, style = Airy.Page, color = MikaTheme.colors.ink)
                content()
                Spacer(Modifier.height(48.dp))
            }
        }
    }
}

@Composable
fun AiryGroup(name: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 40.dp)) {
        Text(name, Modifier.padding(horizontal = Airy.Side).padding(bottom = 4.dp).semantics { heading() }, style = Airy.Group, color = MikaTheme.colors.accentInk)
        content()
    }
}

/** One thing to open. [warn] colours the value when it needs a hand. */
@Composable
fun AiryRow(title: String, value: String? = null, hint: String? = null, warn: Boolean = false, quiet: Boolean = false, modifier: Modifier = Modifier, onClick: (() -> Unit)? = null) {
    val c = MikaTheme.colors
    AiryLine(title, hint, quiet, modifier.then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)) {
        if (!value.isNullOrEmpty()) Text(value, style = Airy.Value, color = if (warn) c.warn else c.ink3, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (onClick != null) RowChevron()
    }
}

/** One thing that is on or off: the whole line is the switch, so a shaky finger need not hit the small one. */
@Composable
fun AirySwitch(title: String, on: Boolean, hint: String? = null, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    AiryLine(title, hint, false, modifier.toggleable(on, role = Role.Switch, onValueChange = onChange)) {
        Box(Modifier.clearAndSetSemantics {}) { MikaSwitch(on, onChange) }
    }
}

@Composable
private fun AiryLine(title: String, hint: String?, quiet: Boolean, modifier: Modifier, end: @Composable RowScope.() -> Unit) {
    val c = MikaTheme.colors
    Row(
        modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = Airy.Side, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Airy.Title, color = if (quiet) c.ink2 else c.ink)
            if (!hint.isNullOrEmpty()) Text(hint, style = Airy.Hint, color = c.ink3)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), content = end)
    }
}

/** How things stand, under the page's name: a quiet dot when all is well. */
@Composable
fun AiryStatus(text: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(horizontal = Airy.Side).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(10.dp).background(MikaTheme.colors.ok, CircleShape))
        Text(text, style = Airy.Value, color = MikaTheme.colors.ink2)
    }
}

/** The one block on the page with a ground of its own: something has to be done before Vela can work. */
@Composable
fun AiryTrouble(title: String, detail: String?, action: String, modifier: Modifier = Modifier, onAction: () -> Unit) {
    val c = MikaTheme.colors
    Column(
        modifier.fillMaxWidth().padding(horizontal = Airy.Side).padding(top = 24.dp).clip(RoundedCornerShape(24.dp)).background(c.accentSoft).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = Airy.Title, color = c.ink)
        if (!detail.isNullOrEmpty()) Text(detail, style = Airy.Hint, color = c.ink2)
        Spacer(Modifier.height(4.dp))
        MikaButton(action, onAction, Modifier.fillMaxWidth())
    }
}

/** A few words under a line, for what cannot be said shorter. */
@Composable
fun AiryNote(text: String, color: Color = MikaTheme.colors.ink3) =
    Text(text, Modifier.padding(horizontal = Airy.Side).padding(top = 4.dp, bottom = 8.dp), style = Airy.Hint, color = color)
