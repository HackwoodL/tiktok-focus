package io.github.hackwoodl.tiktokfocus

import android.util.Log
import de.robv.android.xposed.XposedBridge
import io.github.hackwoodl.tiktokfocus.core.model.ModuleConfig

object XLog {

    fun i(msg: String) {
        try { Log.i(ModuleConfig.LOG_TAG, msg) } catch (_: Throwable) {}
        try { XposedBridge.log("[${ModuleConfig.LOG_TAG}] $msg") } catch (_: Throwable) {}
    }

    fun d(msg: String) {
        try { Log.d(ModuleConfig.LOG_TAG, msg) } catch (_: Throwable) {}
    }

    fun e(msg: String, t: Throwable? = null) {
        try { Log.e(ModuleConfig.LOG_TAG, msg, t) } catch (_: Throwable) {}
        try {
            XposedBridge.log("[${ModuleConfig.LOG_TAG}][E] $msg")
            if (t != null) XposedBridge.log(t)
        } catch (_: Throwable) {}
    }
}
