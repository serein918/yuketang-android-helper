package com.yuketang.helper

import android.app.Application
import com.yuketang.helper.data.AppStorage
import com.yuketang.helper.data.PersistentCookieJar
import com.yuketang.helper.network.AiApiClient
import com.yuketang.helper.network.YuketangApi
import com.yuketang.helper.service.ClassroomSessionManager
import com.yuketang.helper.service.NotificationHelper

class YuketangApplication : Application() {
    lateinit var storage: AppStorage
        private set
    lateinit var cookieJar: PersistentCookieJar
        private set
    lateinit var api: YuketangApi
        private set
    lateinit var aiApiClient: AiApiClient
        private set
    lateinit var notificationHelper: NotificationHelper
        private set
    lateinit var sessionManager: ClassroomSessionManager
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        storage = AppStorage(this)
        var tempMode = false
        cookieJar = PersistentCookieJar(storage) {
            if (tempMode) "_temp_" else storage.activeUid
        }
        api = YuketangApi(storage, cookieJar) { enabled ->
            tempMode = enabled
        }
        aiApiClient = AiApiClient()
        notificationHelper = NotificationHelper(this)
        notificationHelper.createChannels()
        sessionManager = ClassroomSessionManager(storage, api, aiApiClient, notificationHelper)
    }

    companion object {
        lateinit var instance: YuketangApplication
            private set
    }
}
