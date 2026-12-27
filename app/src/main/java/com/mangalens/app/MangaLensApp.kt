package com.mangalens.app

import android.app.Application
import com.mangalens.app.core.SettingsStore
import com.mangalens.app.engine.LlamaBridge
import com.mangalens.app.engine.MangaPipeline
import com.mangalens.app.modelhub.ModelDownloader
import com.mangalens.app.modelhub.ModelRegistry

class MangaLensApp : Application() {
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var modelRegistry: ModelRegistry
        private set
    lateinit var modelDownloader: ModelDownloader
        private set
    lateinit var pipeline: MangaPipeline
        private set

    override fun onCreate() {
        super.onCreate()
        LlamaBridge.init(this)
        settingsStore = SettingsStore(this)
        modelRegistry = ModelRegistry(this)
        modelDownloader = ModelDownloader(this, modelRegistry)
        pipeline = MangaPipeline(this, modelRegistry)
    }
}
