// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import uk.jj.tracewire.data.Intro
import uk.jj.tracewire.graph
import uk.jj.tracewire.ui.theme.LocalTw
import uk.jj.tracewire.ui.theme.TracewireTheme

enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Dashboard),
    LIVE("Live", Icons.Rounded.Timeline),
    MAP("Map", Icons.Rounded.Public),
    APPS("Apps", Icons.Rounded.Apps),
    SETTINGS("Settings", Icons.Rounded.Settings),
}

sealed interface Route {
    data class Conn(val id: Long) : Route
    data class App(val uid: Int) : Route
    data object Usage : Route
    data object Plan : Route
    data object Alerts : Route
    data object Night : Route
    data object Protection : Route
    data object Export : Route
}

/** Lets any screen open a connection or an app. */
class Nav(val open: (Route) -> Unit, val tab: (Tab) -> Unit, val liveFilter: androidx.compose.runtime.MutableState<LiveFilter>)

@Composable
fun Root(skipIntro: Boolean = false) {
    val ctx = LocalContext.current
    val g = ctx.graph
    val s by g.settings.state.collectAsState()
    TracewireTheme(s.theme) {
        val intro = remember {
            when {
                skipIntro || s.intro == Intro.OFF -> null
                s.intro == Intro.FULL -> false
                s.intro == Intro.SHORT -> true
                else -> s.introSeen // SMART: full the first time, short after
            }
        }
        var stage by rememberSaveable { mutableStateOf(if (intro == null) 1 else 0) }
        val locked by g.locked.collectAsState()
        SecureWindow(s.lock && s.hideRecents)
        androidx.compose.foundation.layout.Box {
            AnimatedContent(
                stage,
                transitionSpec = { fadeIn(tween(450)) togetherWith fadeOut(tween(350)) },
                label = "stage",
            ) { st ->
                when (st) {
                    0 -> Opening(short = intro == true) { g.settings.setIntroSeen(); stage = 1 }
                    else -> if (!s.onboarded) Onboarding(onFinished = {}) else Main()
                }
            }
            // The optional app lock covers everything, after the opening animation.
            androidx.compose.animation.AnimatedVisibility(locked && s.lock && stage == 1, enter = fadeIn(tween(250)), exit = fadeOut(tween(400))) {
                LockScreen { g.locked.value = false }
            }
        }
    }
}

@Composable
fun Main() {
    val tw = LocalTw.current
    val g = LocalContext.current.graph
    // Monthly check for newer lists, quietly in the background.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (g.settings.v.listsAuto && g.intel.dueForMonthlyCheck()) g.intel.update()
    }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val stack = remember { mutableStateListOf<Route>() }
    val liveFilter = rememberSaveable { mutableStateOf(LiveFilter.ALL) }
    val nav = remember { Nav(open = { stack.add(it) }, tab = { tab = it; stack.clear() }, liveFilter = liveFilter) }
    // Watching only ever starts from inside the app. If it was watching before the phone restarted or
    // Tracewire updated, opening the app starts it again (with a note first if another VPN is on).
    val ctx = LocalContext.current
    val locked by g.locked.collectAsState()
    val start = rememberStarter(onDeclined = { g.settings.setWantRunning(false) })
    val askStart by g.askStart.collectAsState()
    var resumeChecked by rememberSaveable { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(locked, askStart) {
        if (locked && g.settings.v.lock) return@LaunchedEffect
        val running = g.monitor.status.value.phase != uk.jj.tracewire.service.Monitor.Phase.STOPPED
        if (askStart) { g.askStart.value = false; if (!running) start(); return@LaunchedEffect }
        if (resumeChecked) return@LaunchedEffect
        resumeChecked = true
        val s = g.settings.v
        val allowed = try { android.net.VpnService.prepare(ctx) == null } catch (_: Exception) { false }
        if (s.autoStart && s.wantRunning && !running && allowed) start()
    }
    // Notifications ask to open a particular page.
    val link by g.deepLink.collectAsState()
    androidx.compose.runtime.LaunchedEffect(link) {
        val l = link ?: return@LaunchedEffect
        g.deepLink.value = null
        when {
            l == "plan" -> stack.add(Route.Plan)
            l == "night" -> stack.add(Route.Night)
            l == "alerts" -> stack.add(Route.Alerts)
            l == "usage" -> stack.add(Route.Usage)
            l == "protection" -> stack.add(Route.Protection)
            l == "export" -> stack.add(Route.Export)
            l.startsWith("app:") -> l.removePrefix("app:").toIntOrNull()?.let { stack.add(Route.App(it)) }
        }
    }
    BackHandler(enabled = stack.isNotEmpty() || tab != Tab.HOME) {
        if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) else tab = Tab.HOME
    }
    Backdrop {
        val target = stack.size to stack.lastOrNull()
        AnimatedContent(
            target,
            transitionSpec = {
                if (targetState.first > initialState.first)
                    (slideInHorizontally(tween(340)) { it / 3 } + fadeIn(tween(300))) togetherWith fadeOut(tween(200))
                else
                    fadeIn(tween(260)) togetherWith (slideOutHorizontally(tween(300)) { it / 3 } + fadeOut(tween(220)))
            },
            label = "route",
        ) { (_, r) ->
            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                when (r) {
                    null -> Column(Modifier.fillMaxSize()) {
                        Box(Modifier.weight(1f)) {
                            AnimatedContent(tab, transitionSpec = {
                                (fadeIn(tween(260)) + scaleIn(tween(260), initialScale = 0.985f)) togetherWith fadeOut(tween(160))
                            }, label = "tab") { t ->
                                when (t) {
                                    Tab.HOME -> Home(nav)
                                    Tab.LIVE -> Live(nav)
                                    Tab.MAP -> MapScreen(nav)
                                    Tab.APPS -> AppsScreen(nav)
                                    Tab.SETTINGS -> SettingsScreen(nav)
                                }
                            }
                        }
                        BottomBar(tab) { tab = it }
                    }
                    is Route.Conn -> ConnDetail(r.id, nav) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    is Route.App -> AppDetail(r.uid, nav) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    Route.Usage -> UsageScreen(nav) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    Route.Plan -> PlanScreen { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    Route.Alerts -> AlertsScreen(nav) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    Route.Night -> NightScreen(nav) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    Route.Protection -> ProtectionScreen(nav) { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                    Route.Export -> ExportScreen { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
                }
            }
        }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    val tw = LocalTw.current
    val haptic = LocalHapticFeedback.current
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth().clip(shape)
                .background(Brush.verticalGradient(listOf(tw.cardHi, tw.card)))
                .border(1.dp, tw.border, shape)
                .padding(6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Tab.entries.forEach { t ->
                val sel = t == current
                val bg = if (sel) tw.accent.copy(alpha = 0.16f) else androidx.compose.ui.graphics.Color.Transparent
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(22.dp)).background(bg)
                        .clickable(remember { MutableInteractionSource() }, null) {
                            if (!sel) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(t)
                        }
                        .padding(vertical = 8.dp)
                        .testTag("tab_${t.name}"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(t.icon, t.label, tint = if (sel) tw.accent else tw.faint, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.height(2.dp))
                    Text(t.label, style = MaterialTheme.typography.labelMedium, color = if (sel) tw.accent else tw.faint)
                }
            }
        }
    }
}
