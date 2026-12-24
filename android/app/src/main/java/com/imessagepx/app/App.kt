package com.imessagepx.app

import android.app.Application
import com.imessagepx.app.data.ChatRepository
import com.imessagepx.app.data.LocalCache
import com.imessagepx.app.data.SettingsStore

class App : Application() {
    lateinit var settings: SettingsStore
        private set
    lateinit var cache: LocalCache
        private set
    lateinit var repository: ChatRepository
        private set

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        cache = LocalCache(this)
        repository = ChatRepository(settings, cache = cache)
    }
}
