package io.github.hackwoodl.tiktokfocus.hook

import android.media.AudioTrack
import android.os.SystemClock
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import io.github.hackwoodl.tiktokfocus.XLog
import io.github.hackwoodl.tiktokfocus.core.logic.TikTokFocusPolicy
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/**
 * Three-layer focus-gated audio silencer verified against TikTok v47.9.3 DEX:
 * 1. com.ss.ttm.player.TTPlayer native JNI layer (_prepare / _start / _setVolume / _setAudioVolume /
 *    _setIntValue(key=12) / _release): unobfuscated native symbols covering BOTH short videos and LIVE,
 *    even when libttmplayer.so outputs via native OpenSL ES / AAudio;
 * 2. com.ss.ttvideoengine.TTVideoEngine Java layer (play / start / prepare / setSurface / release +
 *    signature-resolved (float, float) volume setter + pause());
 * 3. android.media.AudioTrack ultimate fallback.
 *
 * Thread-safe native handle lifecycle: _release removes the handle under handleLock BEFORE native frees it,
 * preventing use-after-free races.
 */
class TikTokAudioSilencer {

    @Volatile var muted: Boolean = false
        private set

    private val handleLock = Any()
    private val engineLock = Any()
    private val activeTtHandles = HashSet<Long>()
    private val savedAudioVolumes = HashMap<Long, Float>()
    private val engines = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val pausedTracker = TikTokFocusPolicy.PausedEngineTracker()
    private val silencerCallingPause = ThreadLocal<Boolean>()
    private val audioTracks = Collections.newSetFromMap(WeakHashMap<AudioTrack, Boolean>())

    @Volatile private var ttSetIntValueMethod: Method? = null
    @Volatile private var ttSetVolumeMethod: Method? = null
    @Volatile private var ttSetAudioVolumeMethod: Method? = null
    @Volatile private var engineSetVolumeMethod: Method? = null
    @Volatile private var lastEnforceMono = 0L

    fun install(classLoader: ClassLoader) {
        installTtPlayerNativeHooks(classLoader)
        installTtVideoEngineHooks(classLoader)
        installAudioTrackHooks()
    }

    fun setMuted(mute: Boolean, force: Boolean = false) {
        val stateChanged = muted != mute
        muted = mute
        val nowMono = SystemClock.elapsedRealtime()
        if (!stateChanged && !force && (nowMono - lastEnforceMono) < ENFORCE_THROTTLE_MS) {
            return
        }
        lastEnforceMono = nowMono
        if (mute) {
            enforceMuteAll(pauseUnpausedEngines = stateChanged)
        } else {
            restoreAll()
        }
    }

    private fun installTtPlayerNativeHooks(classLoader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists(HookAnchors.TT_PLAYER_CLASS, classLoader)
        if (clazz == null) {
            XLog.d("未找到 TTPlayer 类（将由 TTVideoEngine 与 AudioTrack 兜底）")
            return
        }
        try {
            ttSetIntValueMethod = clazz.declaredMethods.firstOrNull {
                it.name == "_setIntValue" &&
                    it.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType))
            }?.apply { isAccessible = true }

            ttSetVolumeMethod = clazz.declaredMethods.firstOrNull {
                it.name == "_setVolume" &&
                    it.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType, Float::class.javaPrimitiveType, Float::class.javaPrimitiveType))
            }?.apply { isAccessible = true }

            ttSetAudioVolumeMethod = clazz.declaredMethods.firstOrNull {
                it.name == "_setAudioVolume" &&
                    it.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType, Float::class.javaPrimitiveType))
            }?.apply { isAccessible = true }

            // Track handles & pre-mute BEFORE _prepare / _start plays frame 0 (zero cold-start leak)
            for (mName in listOf("_prepare", "_start")) {
                try {
                    XposedBridge.hookAllMethods(clazz, mName, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val handle = (param.args?.firstOrNull() as? Long) ?: return
                            if (handle == 0L) return
                            synchronized(handleLock) {
                                activeTtHandles.add(handle)
                                if (muted) {
                                    applyNativeMuteLocked(handle, true)
                                }
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!muted) return
                            val handle = (param.args?.firstOrNull() as? Long) ?: return
                            if (handle == 0L) return
                            synchronized(handleLock) {
                                if (handle in activeTtHandles && muted) {
                                    applyNativeMuteLocked(handle, true)
                                }
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            // Remove handle BEFORE native _release / _close / _prevClose tears down C++ TTPlayer state
            for (closeName in listOf("_release", "_close", "_prevClose")) {
                try {
                    XposedBridge.hookAllMethods(clazz, closeName, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val handle = (param.args?.firstOrNull() as? Long) ?: return
                            synchronized(handleLock) {
                                activeTtHandles.remove(handle)
                                savedAudioVolumes.remove(handle)
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            // Intercept unmute via _setIntValue(handle, 12, 0) while muted (no lock acquired to prevent re-entrancy)
            try {
                XposedBridge.hookAllMethods(clazz, "_setIntValue", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muted) return
                        val args = param.args ?: return
                        if (args.size >= 3 && args[1] == HookAnchors.TT_PLAYER_OPTION_IS_MUTE && args[2] == 0) {
                            args[2] = 1
                        }
                    }
                })
            } catch (_: Throwable) {}

            // Intercept batched unmute via _setIntValueArray(handle, keys[], values[]) while muted
            try {
                XposedBridge.hookAllMethods(clazz, "_setIntValueArray", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muted) return
                        val args = param.args ?: return
                        if (args.size >= 3) {
                            val keys = args[1] as? IntArray ?: return
                            val values = args[2] as? IntArray ?: return
                            val count = minOf(keys.size, values.size)
                            for (i in 0 until count) {
                                if (keys[i] == HookAnchors.TT_PLAYER_OPTION_IS_MUTE && values[i] == 0) {
                                    values[i] = 1
                                }
                            }
                        }
                    }
                })
            } catch (_: Throwable) {}

            // Intercept _setVolume(handle, left, right) while muted
            try {
                XposedBridge.hookAllMethods(clazz, "_setVolume", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muted) return
                        val args = param.args ?: return
                        for (i in 1 until args.size) {
                            if (args[i] is Float) args[i] = 0f
                        }
                    }
                })
            } catch (_: Throwable) {}

            // Intercept _setAudioVolume(handle, vol) while muted and remember original volume for clean restoration
            try {
                XposedBridge.hookAllMethods(clazz, "_setAudioVolume", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!muted) return
                        val args = param.args ?: return
                        if (args.size >= 2) {
                            val handle = args[0] as? Long ?: 0L
                            val vol = args[1] as? Float ?: return
                            if (handle != 0L && vol > 0f) {
                                synchronized(handleLock) {
                                    savedAudioVolumes[handle] = vol
                                }
                            }
                            args[1] = 0f
                        }
                    }
                })
            } catch (_: Throwable) {}

            XLog.i("已挂 TTPlayer Native JNI 静音钩子（零冷启动漏音 + 直播/短视频全覆盖）")
        } catch (t: Throwable) {
            XLog.e("挂载 TTPlayer Native Hook 失败（已降级至上层兜底）", t)
        }
    }

    private fun installTtVideoEngineHooks(classLoader: ClassLoader) {
        val clazz = XposedHelpers.findClassIfExists(HookAnchors.TT_VIDEO_ENGINE_CLASS, classLoader)
        if (clazz == null) {
            XLog.d("未找到 TTVideoEngine 类（跳过）")
            return
        }
        try {
            // Signature-resolve setVolume(float, float): unobfuscated or obfuscated (LIZ in v47.9.3)
            val volMethod = clazz.declaredMethods.firstOrNull { m ->
                !Modifier.isStatic(m.modifiers) &&
                    m.returnType == Void.TYPE &&
                    m.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType, Float::class.javaPrimitiveType))
            }?.apply { isAccessible = true }
            engineSetVolumeMethod = volMethod

            if (volMethod != null) {
                try {
                    XposedBridge.hookMethod(volMethod, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!muted) return
                            val args = param.args ?: return
                            if (args.size >= 2) {
                                args[0] = 0f
                                args[1] = 0f
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            try {
                XposedBridge.hookAllConstructors(clazz, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val e = param.thisObject ?: return
                        synchronized(engineLock) { engines.add(e) }
                        if (muted) silenceEngine(e, pause = false)
                    }
                })
            } catch (_: Throwable) {}

            for (m in HookAnchors.TT_VIDEO_ENGINE_CAPTURE_METHODS) {
                val isPlaybackStart = m in HookAnchors.TT_VIDEO_ENGINE_PLAYBACK_START_METHODS
                try {
                    XposedBridge.hookAllMethods(clazz, m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            synchronized(engineLock) {
                                engines.add(e)
                                if (isPlaybackStart) {
                                    pausedTracker.onPlaybackRequested(e)
                                }
                            }
                            if (muted) silenceEngine(e, pause = false)
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            if (muted) silenceEngine(e, pause = isPlaybackStart)
                        }
                    })
                } catch (_: Throwable) {}
            }

            try {
                XposedBridge.hookAllMethods(clazz, "pause", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (silencerCallingPause.get() == true) return
                        val e = param.thisObject ?: return
                        synchronized(engineLock) {
                            pausedTracker.onHostPausedOrStopped(e)
                        }
                    }
                })
            } catch (_: Throwable) {}

            for (stopMethod in HookAnchors.TT_VIDEO_ENGINE_STOP_METHODS) {
                try {
                    XposedBridge.hookAllMethods(clazz, stopMethod, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            synchronized(engineLock) {
                                pausedTracker.onHostPausedOrStopped(e)
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            for (relMethod in HookAnchors.TT_VIDEO_ENGINE_RELEASE_METHODS) {
                try {
                    XposedBridge.hookAllMethods(clazz, relMethod, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val e = param.thisObject ?: return
                            synchronized(engineLock) {
                                engines.remove(e)
                                pausedTracker.onReleased(e)
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }

            // Also hook unobfuscated setIsMute / setMute / setVolume if present on future/regional builds
            for (m in listOf("setIsMute", "setMute", "setMuted")) {
                try {
                    XposedBridge.hookAllMethods(clazz, m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!muted) return
                            val a = param.args ?: return
                            if (a.isNotEmpty() && a[0] is Boolean && a[0] == false) a[0] = true
                        }
                    })
                } catch (_: Throwable) {}
            }

            XLog.i("已挂 TTVideoEngine 静音钩子 volMethod=${volMethod?.name ?: "none"}")
        } catch (t: Throwable) {
            XLog.e("挂载 TTVideoEngine Hook 失败", t)
        }
    }

    private fun installAudioTrackHooks() {
        try {
            XposedBridge.hookAllConstructors(AudioTrack::class.java, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val t = param.thisObject as? AudioTrack ?: return
                    synchronized(audioTracks) { audioTracks.add(t) }
                    if (muted) applyTrackVolume(t, 0f)
                }
            })
            XposedBridge.hookAllMethods(AudioTrack::class.java, "play", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val t = param.thisObject as? AudioTrack ?: return
                    synchronized(audioTracks) { audioTracks.add(t) }
                    if (muted) applyTrackVolume(t, 0f)
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val t = param.thisObject as? AudioTrack ?: return
                    if (muted) applyTrackVolume(t, 0f)
                }
            })
            for (m in listOf("setVolume", "setStereoVolume")) {
                try {
                    XposedBridge.hookAllMethods(AudioTrack::class.java, m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!muted) return
                            val args = param.args ?: return
                            for (i in args.indices) {
                                if (args[i] is Float) args[i] = 0f
                            }
                        }
                    })
                } catch (_: Throwable) {}
            }
            XLog.i("已挂 AudioTrack 静音兜底钩子")
        } catch (t: Throwable) {
            XLog.e("挂载 AudioTrack Hook 失败", t)
        }
    }

    /**
     * Resumes the most recently active playback engine paused by this silencer.
     * MUST only be invoked on explicit "Take a Break" (startBrowseSession) or when disabling
     * masterEnabled while actively on a feed; never called from restoreAll() on Inbox / Profile / Search.
     */
    fun resumePausedEngines() {
        if (muted) return
        val candidates = synchronized(engineLock) {
            pausedTracker.drainEnginesToResume()
        }
        for (engine in candidates) {
            val released = try {
                XposedHelpers.callMethod(engine, "isReleased") as? Boolean == true
            } catch (_: Throwable) {
                false
            }
            if (released) continue
            unsilenceEngine(engine)
            var resumed = false
            try {
                XposedHelpers.callMethod(engine, "play")
                resumed = true
            } catch (_: Throwable) {}
            if (!resumed) {
                try {
                    XposedHelpers.callMethod(engine, "start")
                    resumed = true
                } catch (_: Throwable) {}
            }
            if (resumed) break
        }
    }

    private fun enforceMuteAll(pauseUnpausedEngines: Boolean) {
        synchronized(handleLock) {
            for (h in activeTtHandles) {
                applyNativeMuteLocked(h, true)
            }
        }
        snapshotEngines().forEach { engine ->
            val needPause = synchronized(engineLock) {
                if (pauseUnpausedEngines) {
                    !pausedTracker.isAlreadyPausedBySilencer(engine)
                } else {
                    pausedTracker.shouldSilencerPause(engine)
                }
            }
            silenceEngine(engine, pause = needPause)
        }
        snapshotTracks().forEach { applyTrackVolume(it, 0f) }
    }

    private fun restoreAll() {
        synchronized(handleLock) {
            for (h in activeTtHandles) {
                applyNativeMuteLocked(h, false)
            }
        }
        snapshotEngines().forEach { unsilenceEngine(it) }
        snapshotTracks().forEach { applyTrackVolume(it, 1f) }
    }

    private fun applyNativeMuteLocked(handle: Long, mute: Boolean) {
        if (handle == 0L) return
        try {
            ttSetIntValueMethod?.invoke(null, handle, HookAnchors.TT_PLAYER_OPTION_IS_MUTE, if (mute) 1 else 0)
        } catch (_: Throwable) {}
        try {
            val vol = if (mute) 0f else 1f
            ttSetVolumeMethod?.invoke(null, handle, vol, vol)
        } catch (_: Throwable) {}
        if (!mute) {
            val savedVol = savedAudioVolumes.remove(handle)
            if (savedVol != null && savedVol > 0f) {
                try {
                    ttSetAudioVolumeMethod?.invoke(null, handle, savedVol)
                } catch (_: Throwable) {}
            }
        }
    }

    private fun silenceEngine(engine: Any, pause: Boolean) {
        try {
            engineSetVolumeMethod?.invoke(engine, 0f, 0f)
        } catch (_: Throwable) {}
        if (pause) {
            val prev = silencerCallingPause.get() == true
            silencerCallingPause.set(true)
            var pausedOk = false
            try {
                XposedHelpers.callMethod(engine, "pause")
                pausedOk = true
            } catch (_: Throwable) {
            } finally {
                if (prev) {
                    silencerCallingPause.set(true)
                } else {
                    silencerCallingPause.remove()
                }
            }
            if (pausedOk) {
                synchronized(engineLock) {
                    pausedTracker.onSilencerPaused(engine)
                }
            }
        }
    }

    private fun unsilenceEngine(engine: Any) {
        try {
            engineSetVolumeMethod?.invoke(engine, 1f, 1f)
        } catch (_: Throwable) {}
    }

    private fun applyTrackVolume(track: AudioTrack, vol: Float) {
        try {
            if (track.state != AudioTrack.STATE_UNINITIALIZED) {
                var ok = false
                try {
                    XposedHelpers.callMethod(track, "setVolume", vol)
                    ok = true
                } catch (_: Throwable) {}
                if (!ok) {
                    try { XposedHelpers.callMethod(track, "setStereoVolume", vol, vol) } catch (_: Throwable) {}
                }
            }
        } catch (_: Throwable) {}
    }

    private fun snapshotEngines(): List<Any> = try {
        synchronized(engineLock) { engines.toList() }
    } catch (_: Throwable) {
        emptyList()
    }

    private fun snapshotTracks(): List<AudioTrack> = try {
        synchronized(audioTracks) { audioTracks.toList() }
    } catch (_: Throwable) {
        emptyList()
    }

    companion object {
        private const val ENFORCE_THROTTLE_MS = 500L
    }
}
