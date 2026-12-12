package com.pixeltune.app

import android.app.Application

class PixelTuneApp : Application() {

    lateinit var repository: com.pixeltune.app.data.ConversionRepository
        private set
    lateinit var settings: com.pixeltune.app.data.SettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = com.pixeltune.app.data.ConversionRepository(this)
        settings = com.pixeltune.app.data.SettingsRepository(this)
    }
}
