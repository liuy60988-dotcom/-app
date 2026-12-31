package com.example

import android.app.Application
import com.example.data.db.PhotoReviewDatabase
import com.example.data.repository.PhotoReviewRepository
import com.example.settings.SettingsRepository

class AppContainer(application: Application) {
    val database: PhotoReviewDatabase = PhotoReviewDatabase.getInstance(application)
    val settingsRepository: SettingsRepository = SettingsRepository(application)
    val repository: PhotoReviewRepository = PhotoReviewRepository(application, database)
}

class PhotoReviewApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
