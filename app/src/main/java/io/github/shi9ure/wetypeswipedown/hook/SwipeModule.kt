package io.github.shi9ure.wetypeswipedown.hook

import android.content.SharedPreferences
import android.inputmethodservice.InputMethodService
import android.util.Log
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import io.github.shi9ure.wetypeswipedown.config.SwipeConfig
import java.lang.ref.WeakReference

class SwipeModule : XposedModule() {

    companion object {
        private const val TAG = "WeTypeSwipeDown"
        private const val WETYPE_PKG = "com.tencent.wetype"
        private const val WETYPE_IME = "com.tencent.wetype.plugin.hld.WxHldService"
    }

    @Volatile
    private var currentConfig: SwipeConfig = SwipeConfig.defaultConfig()

    private var watchingIme = false
    private var imeRef: WeakReference<InputMethodService>? = null

    // Service callbacks and keyboard dispatch run on the main thread. Two loaders
    // may resolve the same keyboard class, so deduplicate by Class, not its name.
    private val installedKeyboards = mutableSetOf<Class<*>>()

    private var remotePrefs: SharedPreferences? = null
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        currentConfig = SwipeConfig.fromPrefs(prefs)
        log(Log.INFO, TAG, "Config hot-reloaded: enabled=${currentConfig.enabled}, threshold=${currentConfig.thresholdDp}dp, bindings=${currentConfig.bindings.size}")
    }

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        log(Log.INFO, TAG, "Loaded in process=${param.processName}, framework=$frameworkName ($frameworkVersion, API $apiVersion)")
    }

    @Synchronized
    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != WETYPE_PKG || watchingIme) return

        try {
            val prefs = getRemotePreferences(SwipeConfig.PREFS_GROUP)
            remotePrefs = prefs
            currentConfig = SwipeConfig.fromPrefs(prefs)
            prefs.registerOnSharedPreferenceChangeListener(prefListener)
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "Failed to load RemotePreferences, using defaults", t)
            currentConfig = SwipeConfig.defaultConfig()
        }

        // A hot patch may replace the package loader after onPackageReady.
        // Do not resolve any WeType classes until the actual IME exists.
        val imeClass = InputMethodService::class.java
        try {
            val packageLoader = param.classLoader
            hook(imeClass.getDeclaredMethod("onCreate"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val result = chain.proceed()
                    val ime = chain.thisObject as? InputMethodService
                    if (ime != null && ime.javaClass.name == WETYPE_IME) {
                        try {
                            bindIme(ime, packageLoader)
                        } catch (t: Throwable) {
                            log(Log.ERROR, TAG, "Could not bind WeType keyboard", t)
                        }
                    }
                    result
                }
            watchingIme = true
            hook(imeClass.getDeclaredMethod("onDestroy"))
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    if (imeRef?.get() === chain.thisObject) imeRef = null
                    chain.proceed()
                }
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "Could not observe IME lifecycle", t)
        }
    }

    private fun bindIme(ime: InputMethodService, packageLoader: ClassLoader) {
        imeRef = WeakReference(ime)
        val loader = checkNotNull(ime.javaClass.classLoader)
        log(Log.INFO, TAG, "IME loader=${loader.javaClass.simpleName}, changed=${loader !== packageLoader}")
        val keyboard = Class.forName(WeTypeHook.CLS_S2_QWERTY, false, loader)
        if (keyboard in installedKeyboards) return
        val hook = WeTypeHook(this, { currentConfig }, { imeRef?.get() })
        if (hook.install(keyboard)) installedKeyboards.add(keyboard)
    }
}
