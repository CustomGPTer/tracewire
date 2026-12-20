// SPDX-License-Identifier: GPL-3.0-only
// Tracewire – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.tracewire

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import uk.jj.tracewire.ui.Root

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        val link = intent?.getStringExtra(uk.jj.tracewire.service.Notifier.EXTRA_OPEN)
        link?.let { graph.deepLink.value = it }
        if (intent?.getBooleanExtra(uk.jj.tracewire.service.OtherVpn.EXTRA_ASK_START, false) == true) graph.askStart.value = true
        // Opening from a notification goes straight in, without the opening animation.
        setContent { Root(skipIntro = savedInstanceState != null || link != null) }
    }

    override fun onStart() {
        super.onStart()
        val s = graph.settings.v
        val away = System.currentTimeMillis() - graph.leftAt
        if (s.lock && (graph.leftAt == 0L || away >= s.lockAfter * 1000L)) graph.locked.value = true
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) graph.leftAt = System.currentTimeMillis()
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(uk.jj.tracewire.service.Notifier.EXTRA_OPEN)?.let { graph.deepLink.value = it }
        if (intent.getBooleanExtra(uk.jj.tracewire.service.OtherVpn.EXTRA_ASK_START, false)) graph.askStart.value = true
    }
}
