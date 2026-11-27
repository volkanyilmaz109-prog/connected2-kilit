package com.volkan.voc2

import android.app.Application
import com.volkan.core.AppConfig
import com.volkan.core.Commitments
import com.volkan.core.Core
import com.volkan.core.Healer

class Voc2App : Application() {
    override fun onCreate() {
        super.onCreate()
        Core.init(
            AppConfig(
                prefsName = "voc2",
                serviceClass = C2LockService::class.java,
                versionName = BuildConfig.VERSION_NAME,
                versionCode = BuildConfig.VERSION_CODE,
                releaseTagPrefix = "voc2-v",
                apkPrefix = "VOC2-",
                partnerService = "com.volkan.c2mblocker/com.volkan.c2mblocker.BlockerService",
            )
        )
        Commitments.register(C2Targets.KIND_TARGETS_SET) { ctx, arg -> C2Targets.setTargets(ctx, arg) }
        Commitments.register(C2Rules.KIND_SCREEN_ALLOW) { ctx, arg -> C2Rules.allow(ctx, arg) }
        // Faz 6: ADB izni verildiyse kendini (ve istenirse diğer uygulamayı) onar.
        Healer.install(this)
    }
}
