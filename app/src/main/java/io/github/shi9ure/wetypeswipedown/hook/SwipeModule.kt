package io.github.shi9ure.wetypeswipedown.hook

import android.content.SharedPreferences
import android.util.Log
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import io.github.shi9ure.wetypeswipedown.config.SwipeConfig

class SwipeModule : XposedModule() {

    companion object {
        private const val TAG = "WeTypeSwipeDown"
        private const val WETYPE_PKG = "com.tencent.wetype"
    }

    @Volatile
    private var currentConfig: SwipeConfig = SwipeConfig.defaultConfig()

    private var remotePrefs: SharedPreferences? = null
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, _ ->
        currentConfig = SwipeConfig.fromPrefs(prefs)
        log(Log.INFO, TAG, "Config hot-reloaded: enabled=${currentConfig.enabled}, threshold=${currentConfig.thresholdDp}dp, bindings=${currentConfig.bindings.size}")
    }

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        log(Log.INFO, TAG, "Loaded in process=${param.processName}, framework=$frameworkName ($frameworkVersion, API $apiVersion)")
    }

    override fun onPackageReady(param: XposedModuleInterface.PackageReadyParam) {
        if (param.packageName != WETYPE_PKG) return

        try {
            val prefs = getRemotePreferences(SwipeConfig.PREFS_GROUP)
            remotePrefs = prefs
            currentConfig = SwipeConfig.fromPrefs(prefs)
            prefs.registerOnSharedPreferenceChangeListener(prefListener)
        } catch (t: Throwable) {
            log(Log.WARN, TAG, "Failed to load RemotePreferences, using defaults", t)
            currentConfig = SwipeConfig.defaultConfig()
        }

        try {
            WeTypeHook(this) { currentConfig }.install(param.classLoader)
        } catch (t: Throwable) {
            log(Log.ERROR, TAG, "Failed to install WeTypeHook", t)
        }
    }
}
