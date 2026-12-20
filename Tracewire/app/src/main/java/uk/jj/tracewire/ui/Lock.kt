// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import uk.jj.tracewire.graph
import uk.jj.tracewire.ui.theme.LocalTw

fun Context.findActivity(): Activity? {
    var c: Context? = this
    while (c is ContextWrapper) { if (c is Activity) return c; c = c.baseContext }
    return null
}

object AppLock {
    /** True if the phone has a screen lock (PIN, pattern, password), which the app lock falls back to. */
    fun available(ctx: Context) = ctx.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true

    /** Fingerprint, face or the phone's own PIN/pattern/password, whichever the person uses. */
    fun ask(activity: Activity, title: String, subtitle: String, onOk: () -> Unit, onFail: (String?) -> Unit = {}) {
        try {
            val b = BiometricPrompt.Builder(activity).setTitle(title).setSubtitle(subtitle)
            if (Build.VERSION.SDK_INT >= 30) b.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL)
            else @Suppress("DEPRECATION") b.setDeviceCredentialAllowed(true)
            b.build().authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onOk()
                override fun onAuthenticationError(code: Int, msg: CharSequence?) = onFail(msg?.toString())
            })
        } catch (e: Exception) { onFail(e.message) }
    }
}

/** Keeps Tracewire's screens out of the recent-apps preview and screenshots while on. */
@Composable
fun SecureWindow(on: Boolean) {
    val act = LocalContext.current.findActivity() ?: return
    DisposableEffect(on) {
        if (on) act.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else act.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose { }
    }
}

/** Covers the app until the person unlocks. Asks straight away; tap the button to ask again. */
@Composable
fun LockScreen(onUnlocked: () -> Unit) {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val act = ctx.findActivity()
    fun ask() { act?.let { AppLock.ask(it, "Unlock Tracewire", "Use your fingerprint, face or screen lock", onOk = onUnlocked) } }
    LaunchedEffect(Unit) { delay(350); ask() }
    BackHandler { act?.moveTaskToBack(true) }
    val t = rememberInfiniteTransition(label = "lock")
    val glow by t.animateFloat(0.35f, 0.8f, infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "glow")
    val spin by t.animateFloat(0f, 360f, infiniteRepeatable(tween(9000, easing = LinearEasing)), label = "spin")
    Box(Modifier.fillMaxSize().background(tw.bg).clickable(enabled = false) {}.testTag("lock_screen"), contentAlignment = Alignment.Center) {
        Backdrop {
            Column(Modifier.fillMaxSize().navigationBarsPadding().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Box(Modifier.size(150.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val c = Offset(size.width / 2, size.height / 2)
                        drawCircle(Brush.radialGradient(listOf(tw.accent.copy(alpha = 0.35f * glow), Color.Transparent), c, size.minDimension / 2), size.minDimension / 2, c)
                        val r = size.minDimension * 0.40f
                        drawCircle(tw.border, r, c, style = Stroke(1.2f * density))
                        rotateArc(spin, c, r, tw.accent)
                    }
                    Box(Modifier.size(72.dp).clip(CircleShape).background(tw.accent.copy(alpha = 0.14f)), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Lock, null, tint = tw.accent, modifier = Modifier.size(34.dp))
                    }
                }
                Spacer(Modifier.height(24.dp))
                Text("Tracewire is locked", style = MaterialTheme.typography.headlineSmall, color = tw.text, textAlign = TextAlign.Center)
                Spacer(Modifier.height(6.dp))
                Text("Watching and blocking carry on while it's locked.", style = MaterialTheme.typography.bodyMedium, color = tw.dim, textAlign = TextAlign.Center)
                Spacer(Modifier.height(32.dp))
                Row(
                    Modifier.clip(CircleShape).background(tw.accent).clickable { ask() }.padding(horizontal = 26.dp, vertical = 14.dp).testTag("unlock"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Fingerprint, null, tint = tw.onAccent, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Unlock", style = MaterialTheme.typography.labelLarge, color = tw.onAccent)
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.rotateArc(deg: Float, c: Offset, r: Float, color: Color) {
    drawArc(
        Brush.sweepGradient(listOf(Color.Transparent, color, Color.Transparent), c),
        deg, 100f, false, Offset(c.x - r, c.y - r), androidx.compose.ui.geometry.Size(r * 2, r * 2),
        style = Stroke(2.4f * density, cap = StrokeCap.Round),
    )
}

/** The Settings card for the lock. Turning it on or off asks first, so nobody else can switch it off. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LockCard() {
    val tw = LocalTw.current
    val ctx = LocalContext.current
    val g = ctx.graph
    val s by g.settings.state.collectAsState()
    fun flip(on: Boolean) {
        val act = ctx.findActivity() ?: return
        if (on && !AppLock.available(ctx)) { Toast.makeText(ctx, "Set a screen lock on your phone first", Toast.LENGTH_LONG).show(); return }
        AppLock.ask(act, if (on) "Turn on app lock" else "Turn off app lock", "Confirm it's you", onOk = { g.settings.setLock(on) })
    }
    Glass(Modifier.fillMaxWidth().testTag("lock_card")) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { flip(!s.lock) }, verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(38.dp).clip(CircleShape).background(tw.accent.copy(alpha = if (s.lock) 0.18f else 0.08f)), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Fingerprint, null, tint = if (s.lock) tw.accent else tw.faint, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Lock with fingerprint or PIN", style = MaterialTheme.typography.titleSmall, color = tw.text)
                Text("Uses your phone's own fingerprint, face or screen lock", style = MaterialTheme.typography.bodySmall, color = tw.dim)
            }
            Switch(s.lock, { flip(it) }, colors = SwitchDefaults.colors(checkedThumbColor = tw.onAccent, checkedTrackColor = tw.accent, uncheckedTrackColor = tw.card, uncheckedBorderColor = tw.border))
        }
        if (s.lock) {
            Spacer(Modifier.height(14.dp))
            Text("Lock again after leaving for", style = MaterialTheme.typography.labelMedium, color = tw.faint)
            Spacer(Modifier.height(8.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Straight away", 60 to "1 minute", 300 to "5 minutes", 1800 to "30 minutes").forEach { (sec, l) ->
                    Chip(l, s.lockAfter == sec) { g.settings.setLockAfter(sec) }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { g.settings.setHideRecents(!s.hideRecents) }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Hide from recent apps", style = MaterialTheme.typography.titleSmall, color = tw.text)
                    Text("Blanks Tracewire in the app switcher and blocks screenshots of it", style = MaterialTheme.typography.bodySmall, color = tw.dim)
                }
                Spacer(Modifier.width(12.dp))
                Switch(s.hideRecents, { g.settings.setHideRecents(it) }, colors = SwitchDefaults.colors(checkedThumbColor = tw.onAccent, checkedTrackColor = tw.accent, uncheckedTrackColor = tw.card, uncheckedBorderColor = tw.border))
            }
        }
    }
}
