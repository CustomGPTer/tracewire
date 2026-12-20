// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.jj.tracewire.intel.Cat
import uk.jj.tracewire.ui.theme.LocalTw
import uk.jj.tracewire.ui.theme.Tw

/** Colour for each kind of company. Trackers are warm; ordinary services are cool. */
fun Cat.color(tw: Tw): Color = when (this) {
    Cat.ADS -> tw.bad
    Cat.ANALYTICS -> tw.warn
    Cat.SOCIAL -> tw.up
    Cat.MEDIA -> Color(0xFF60A5FA)
    Cat.CDN -> tw.dim
    Cat.SERVICE -> tw.good
}

val Cat.short: String get() = when (this) {
    Cat.ADS -> "Ads"; Cat.ANALYTICS -> "Analytics"; Cat.SOCIAL -> "Social"; Cat.MEDIA -> "Media"; Cat.CDN -> "Delivery"; Cat.SERVICE -> "Service"
}

/** What each kind of company does with the connection, in plain words. */
val Cat.explain: String get() = when (this) {
    Cat.ADS -> "Shows or measures adverts, and usually builds a profile of you to target them."
    Cat.ANALYTICS -> "Records how the app is used (screens, taps, crashes) and often shares it with the app maker's partners."
    Cat.SOCIAL -> "A social network's own service or its sharing and login features."
    Cat.MEDIA -> "Video, music or news content."
    Cat.CDN -> "A delivery or hosting network that stores and serves files for many companies."
    Cat.SERVICE -> "A service the app needs to work, such as its own servers, sign-in or messages."
}

/** A tiny coloured tag for a company type, e.g. "Ads". */
@Composable
fun CatTag(cat: Cat, modifier: Modifier = Modifier) {
    val tw = LocalTw.current
    val c = cat.color(tw)
    Row(modifier.clip(RoundedCornerShape(6.dp)).background(c.copy(alpha = 0.15f)).padding(horizontal = 6.dp, vertical = 1.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(cat.short, style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, letterSpacing = 0.3.sp), color = c)
    }
}
