package com.answerai

import android.app.Application
import com.answerai.ai.AnswerEngine
import com.answerai.ai.GeminiAnswerEngine
import com.answerai.data.AnswerCache
import com.answerai.service.AssistantRuntime
import com.answerai.settings.SettingsRepository

/** Manual dependency container. Swap [engine] for a backend-proxied implementation if needed. */
class AppContainer(app: Application) {
    val settings = SettingsRepository(app)
    val runtime = AssistantRuntime()
    val cache = AnswerCache()
    val engine: AnswerEngine = GeminiAnswerEngine()
}

class AnswerApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
