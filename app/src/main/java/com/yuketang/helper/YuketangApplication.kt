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
        // Cookie 归属由 PersistentCookieJar.scopeKey（协程上下文）决定，未指定时回落到当前激活账号
        cookieJar = PersistentCookieJar(storage) { storage.activeUid }
        api = YuketangApi(storage, cookieJar)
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
