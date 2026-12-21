package io.github.hackwoodl.tiktokfocus

import android.os.Process
import de.robv.android.xposed.IXposedHookLoadPackage
import de.robv.android.xposed.callbacks.XC_LoadPackage
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig
import io.github.hackwoodl.tiktokfocus.hook.HostBridgeClient
import io.github.hackwoodl.tiktokfocus.hook.TikTokAudioSilencer
import io.github.hackwoodl.tiktokfocus.hook.TikTokBottomBarGuard
import io.github.hackwoodl.tiktokfocus.hook.TikTokFeedGuard
import java.util.concurrent.atomic.AtomicBoolean

/**
 * LSPosed / Xposed module entry point (classic API 82, compatible with LSPosed v1.9 - v2.x & Android 8.1 - 17).
 * Injects strictly into TikTok's main process (com.zhiliaoapp.musically or com.ss.android.ugc.trill)
 * with AtomicBoolean idempotency protection.
 */
class HookEntry : IXposedHookLoadPackage {

    override fun handleLoadPackage(lpparam: XC_LoadPackage.LoadPackageParam) {
        if (lpparam.packageName !in ModuleConfig.TARGET_PACKAGES) return
        if (lpparam.processName != lpparam.packageName) return

        if (!INSTALLED.compareAndSet(false, true)) {
            XLog.d("检测到同进程重复 handleLoadPackage，已幂等跳过 pid=${Process.myPid()}")
            return
        }

        try {
            // Preload config via LSPosed XSharedPreferences and apply log policy immediately (zero IPC, zero autostart)
            HostBridgeClient.preloadConfig()
            XLog.i("TikTokFocus v${BuildConfig.VERSION_NAME} 注入 ${lpparam.packageName} 主进程 pid=${Process.myPid()}")
            val silencer = TikTokAudioSilencer()
            silencer.install(lpparam.classLoader)

            val bottomBarGuard = TikTokBottomBarGuard()
            val feedGuard = TikTokFeedGuard(silencer, bottomBarGuard)
            bottomBarGuard.onTabSelectionChanged = { tabTag ->
                feedGuard.onBottomTabChanged(tabTag)
            }
            bottomBarGuard.install(lpparam.classLoader)
            feedGuard.install(lpparam.classLoader)
        } catch (t: Throwable) {
            XLog.e("主入口安装 Hook 异常（已忽略，不影响 TikTok 运行）", t)
        }
    }

    companion object {
        private val INSTALLED = AtomicBoolean(false)
    }
}
