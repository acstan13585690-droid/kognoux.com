package com.example

import android.app.Application
import com.example.data.notifications.NotificationHelper
import com.example.data.notifications.OneSignalBridge

class KognouxApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)
        OneSignalBridge.initialize(this)
    }
}
