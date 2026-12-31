/*
 * Deen — Copyright © 2026 TheMeshMaker
 * Licensed under the GNU GPL, version 3 or later, with the additional terms in NOTICE.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.themeshmaker.dunya

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.LocaleList
import androidx.core.content.ContextCompat
import androidx.core.os.UserManagerCompat
import androidx.work.Configuration as WorkConfiguration
import dagger.hilt.android.HiltAndroidApp
import io.github.themeshmaker.dunya.core.alarm.AlarmSync
import io.github.themeshmaker.dunya.core.alarm.AlertNotifications
import io.github.themeshmaker.dunya.core.ui.AppLocales
import io.github.themeshmaker.dunya.feature.widget.PrayerWidgetRenderer
import io.github.themeshmaker.dunya.feature.widget.WidgetSync
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class DeenApplication :
    Application(),
    WorkConfiguration.Provider {

    /** WorkManager starts when first needed instead of with every launch, also if the process began before the first unlock. */
    override val workManagerConfiguration: WorkConfiguration get() = WorkConfiguration.Builder().build()

    @Inject lateinit var alarmSync: AlarmSync

    @Inject lateinit var notifications: AlertNotifications

    @Inject lateinit var widgetSync: WidgetSync

    @Inject lateinit var widget: PrayerWidgetRenderer

    private var locales: LocaleList? = null

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun attachBaseContext(base: Context) {
        // Android 12 and older: notifications and the widget use the language chosen in Settings.
        super.attachBaseContext(AppLocales.wrap(base))
    }

    override fun onCreate() {
        super.onCreate()
        notifications.createChannels()
        locales = resources.configuration.locales

        // The process can start before the first unlock (direct boot) to play Fajr. The user's
        // settings live in credential-encrypted storage, so syncing waits until unlock.
        if (UserManagerCompat.isUserUnlocked(this)) {
            startSync()
        } else {
            ContextCompat.registerReceiver(
                this,
                object : BroadcastReceiver() {
                    override fun onReceive(context: Context, intent: Intent) {
                        unregisterReceiver(this)
                        startSync()
                    }
                },
                IntentFilter(Intent.ACTION_USER_UNLOCKED),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }
    }

    /** The language was changed: the widget and the notification channels are redrawn in it. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (newConfig.locales == locales) return
        locales = newConfig.locales
        notifications.createChannels()
        appScope.launch { widget.updateAll() }
    }

    private fun startSync() {
        alarmSync.start(appScope)
        widgetSync.start(appScope)
    }
}
