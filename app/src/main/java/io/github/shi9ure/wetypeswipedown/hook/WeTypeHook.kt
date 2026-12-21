package io.github.shi9ure.wetypeswipedown.hook

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.util.Log
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import io.github.shi9ure.wetypeswipedown.config.SwipeAction
import io.github.shi9ure.wetypeswipedown.config.SwipeConfig
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

class WeTypeHook(
    private val module: XposedModule,
    private val configProvider: () -> SwipeConfig
) {
    companion object {
        private const val TAG = "WeTypeSwipeDown"
        private const val CLS_WX_HLD_SERVICE = "com.tencent.wetype.plugin.hld.WxHldService"
        private const val CLS_S2_QWERTY = "com.tencent.wetype.plugin.hld.keyboard.selfdraw.S2ChineseQwertyKeyboard"
        private const val CLS_KEY_DATA = "com.tencent.wetype.plugin.hld.keyboard.selfdraw.bean.KeyData"
        private const val MAX_SWIPE_DURATION_MS = 650L
        private val LETTER_ID_REGEX = Regex("^S\\d+_key_([a-zA-Z])$")
    }

    private class GestureState {
        var activeKey: String? = null
        var pointerId: Int = MotionEvent.INVALID_POINTER_ID
        var downX: Float = 0f
        var downY: Float = 0f
        var downTime: Long = 0L
        var triggered: Boolean = false
        var cancelledByOtherDir: Boolean = false

        fun reset() {
            activeKey = null
            pointerId = MotionEvent.INVALID_POINTER_ID
            downX = 0f
            downY = 0f
            downTime = 0L
            triggered = false
            cancelledByOtherDir = false
        }
    }

    @Volatile
    private var imeRef: WeakReference<InputMethodService>? = null

    private val states = WeakHashMap<View, GestureState>()

    private var qwertyBaseClass: Class<*>? = null
    private var getActionButtonMethod: Method? = null
    private var getActionListenerMethod: Method? = null
    private var listenerDispatchMethod: Method? = null
    private var hitTestMethod: Method? = null
    private var keyDataMethod: Method? = null
    private var keyDataField: Field? = null
    private var keyDataGetIdMethod: Method? = null
    private var keyDataGetMainTextMethod: Method? = null

    fun install(classLoader: ClassLoader) {
        val wxHldClass = loadClassOrNull(classLoader, CLS_WX_HLD_SERVICE)
        val s2QwertyClass = loadClassOrNull(classLoader, CLS_S2_QWERTY)
        val keyDataClass = loadClassOrNull(classLoader, CLS_KEY_DATA)

        if (wxHldClass == null || s2QwertyClass == null || keyDataClass == null) {
            logI("Skip process (WeType HLD classes not loaded in this classloader)")
            return
        }

        // 1. Hook WxHldService lifecycle to keep a weak reference to InputMethodService
        hookImeLifecycle(wxHldClass)

        // 2. Dynamically resolve unobfuscated -> obfuscated class & method anchors
        val qBase = s2QwertyClass.superclass
        val sdBase = qBase?.superclass
        if (qBase == null || sdBase == null || !View::class.java.isAssignableFrom(sdBase)) {
            logW("Unexpected keyboard class hierarchy: S2 -> $qBase -> $sdBase")
            return
        }
        qwertyBaseClass = qBase

        val getActionBtn = findMethodUpwards(sdBase, "getActionButton")
        val getActionListener = findMethodUpwards(sdBase, "getKeyboardActionListener")
        if (getActionBtn == null) {
            logW("Could not find getActionButton() on ${sdBase.name}")
            return
        }
        getActionButtonMethod = getActionBtn
        getActionListenerMethod = getActionListener

        if (getActionListener != null) {
            val listenerType = getActionListener.returnType
            listenerDispatchMethod = listenerType.declaredMethods.firstOrNull { m ->
                m.parameterTypes.size == 1 && m.parameterTypes[0] == Int::class.javaPrimitiveType
            }?.apply { isAccessible = true }
        }

        val keyItemClass = getActionBtn.returnType
        hitTestMethod = sdBase.declaredMethods.firstOrNull { m ->
            m.returnType == keyItemClass &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == MotionEvent::class.java &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }?.apply { isAccessible = true }

        keyDataMethod = keyItemClass.declaredMethods.firstOrNull { m ->
            m.returnType == keyDataClass && m.parameterTypes.isEmpty()
        }?.apply { isAccessible = true }

        keyDataField = keyItemClass.declaredFields.firstOrNull { f ->
            f.type == keyDataClass
        }?.apply { isAccessible = true }

        keyDataGetIdMethod = keyDataClass.getMethod("getId")
        keyDataGetMainTextMethod = keyDataClass.getMethod("getMainText")

        // 3. Hook dispatchTouchEvent(MotionEvent) on selfdraw base ViewGroup (selfdraw.o)
        val dispatchMethod = findMethodUpwards(sdBase, "dispatchTouchEvent", MotionEvent::class.java)
        if (dispatchMethod == null) {
            logW("Could not find dispatchTouchEvent(MotionEvent) on ${sdBase.name}")
            return
        }

        module.hook(dispatchMethod)
            .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
            .intercept { chain -> handleDispatchTouchEvent(chain) }

        logI(
            "Hooks installed cleanly: qwertyBase=${qBase.simpleName}, selfdrawBase=${sdBase.simpleName}, " +
                "keyItem=${keyItemClass.simpleName}, hitTest=${hitTestMethod?.name}, " +
                "listenerDispatch=${listenerDispatchMethod?.name}"
        )
    }

    private fun hookImeLifecycle(wxHldClass: Class<*>) {
        findMethodUpwards(wxHldClass, "onCreate")?.let { m ->
            module.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val self = chain.thisObject
                    if (self is InputMethodService && wxHldClass.isInstance(self)) {
                        imeRef = WeakReference(self)
                    }
                    chain.proceed()
                }
        }

        findMethodUpwards(wxHldClass, "onStartInputView", EditorInfo::class.java, Boolean::class.javaPrimitiveType)?.let { m ->
            module.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val self = chain.thisObject
                    if (self is InputMethodService && wxHldClass.isInstance(self)) {
                        imeRef = WeakReference(self)
                    }
                    chain.proceed()
                }
        }

        findMethodUpwards(wxHldClass, "onDestroy")?.let { m ->
            module.hook(m)
                .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                .intercept { chain ->
                    val self = chain.thisObject
                    if (self != null && imeRef?.get() === self) {
                        imeRef = null
                    }
                    chain.proceed()
                }
        }
    }

    private fun handleDispatchTouchEvent(chain: XposedInterface.Chain): Any? {
        val view = chain.thisObject as? View ?: return chain.proceed()
        val event = chain.getArg(0) as? MotionEvent ?: return chain.proceed()

        val qBase = qwertyBaseClass ?: return chain.proceed()
        if (!qBase.isInstance(view)) {
            return chain.proceed()
        }

        val config = configProvider()
        if (!config.enabled) {
            states.remove(view)
            return chain.proceed()
        }

        val ime = imeRef?.get()
        if (config.passwordProtection && isPasswordField(ime?.currentInputEditorInfo)) {
            states.remove(view)
            return chain.proceed()
        }

        val state = states.getOrPut(view) { GestureState() }

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                state.reset()
                // Let WeType process ACTION_DOWN first so key press highlight is instant
                // and WeType computes getActionButton() accurately (incl. split/landscape).
                val result = chain.proceed()

                val keyName = resolvePressedKey(view, event)
                if (keyName != null && hasBindingForKey(config, keyName)) {
                    state.activeKey = keyName
                    state.pointerId = event.getPointerId(0)
                    state.downX = event.x
                    state.downY = event.y
                    state.downTime = event.eventTime
                }
                return result
            }

            MotionEvent.ACTION_POINTER_DOWN -> {
                if (state.triggered) return true
                // Two-thumb fast typing: abort swipe tracking cleanly.
                state.reset()
                return chain.proceed()
            }

            MotionEvent.ACTION_MOVE -> {
                if (state.triggered) return true
                val key = state.activeKey
                if (key == null || state.cancelledByOtherDir) {
                    return chain.proceed()
                }
                val idx = event.findPointerIndex(state.pointerId)
                if (idx < 0) {
                    state.reset()
                    return chain.proceed()
                }

                // Do not hijack long-press voice / symbol popup holds
                if (event.eventTime - state.downTime > MAX_SWIPE_DURATION_MS) {
                    state.cancelledByOtherDir = true
                    return chain.proceed()
                }

                val dx = event.getX(idx) - state.downX
                val dy = event.getY(idx) - state.downY
                val thresholdPx = config.thresholdDp * view.resources.displayMetrics.density

                // Protect horizontal gestures (e.g. Spacebar left/right cursor slide)
                if (abs(dx) > thresholdPx * 0.85f && abs(dx) > abs(dy) * 1.1f) {
                    state.cancelledByOtherDir = true
                    return chain.proceed()
                }

                val matchedAction = matchSwipeAction(config, key, dx, dy, thresholdPx)
                if (matchedAction != SwipeAction.NONE) {
                    fireShortcut(chain, view, event, state, matchedAction, config, ime)
                    return true
                }
                return chain.proceed()
            }

            MotionEvent.ACTION_UP -> {
                if (state.triggered) {
                    state.reset()
                    return true
                }
                val key = state.activeKey
                if (key != null && !state.cancelledByOtherDir && event.eventTime - state.downTime <= MAX_SWIPE_DURATION_MS) {
                    val idx = event.findPointerIndex(state.pointerId)
                    if (idx >= 0) {
                        val dx = event.getX(idx) - state.downX
                        val dy = event.getY(idx) - state.downY
                        val thresholdPx = config.thresholdDp * view.resources.displayMetrics.density
                        val matchedAction = matchSwipeAction(config, key, dx, dy, thresholdPx)
                        if (matchedAction != SwipeAction.NONE) {
                            fireShortcut(chain, view, event, state, matchedAction, config, ime)
                            state.reset()
                            return true
                        }
                    }
                }
                state.reset()
                return chain.proceed()
            }

            MotionEvent.ACTION_CANCEL -> {
                state.reset()
                return chain.proceed()
            }

            else -> return chain.proceed()
        }
    }

    private fun fireShortcut(
        chain: XposedInterface.Chain,
        view: View,
        sourceEvent: MotionEvent,
        state: GestureState,
        action: SwipeAction,
        config: SwipeConfig,
        ime: InputMethodService?
    ) {
        state.triggered = true

        // Send a synthetic ACTION_CANCEL so WeType cleanly clears key highlight,
        // popup bubbles, voice jobs, and commits zero characters.
        val cancelEvent = MotionEvent.obtain(sourceEvent)
        cancelEvent.action = MotionEvent.ACTION_CANCEL
        try {
            chain.proceed(arrayOf(cancelEvent))
        } catch (t: Throwable) {
            logW("Synthetic ACTION_CANCEL dispatch threw: ${t.message}")
        } finally {
            cancelEvent.recycle()
        }

        if (config.haptic) {
            view.performHapticFeedback(
                HapticFeedbackConstants.KEYBOARD_TAP,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            )
        }

        ActionExecutor.execute(
            action = action,
            keyboardView = view,
            imeService = ime,
            getActionListenerMethod = getActionListenerMethod,
            listenerDispatchMethod = listenerDispatchMethod,
            log = ::logW
        )
    }

    private fun hasBindingForKey(config: SwipeConfig, keyName: String): Boolean {
        return when (keyName) {
            "space" -> config.actionFor(SwipeConfig.SLOT_SPACE_UP) != SwipeAction.NONE ||
                config.actionFor(SwipeConfig.SLOT_SPACE_DOWN) != SwipeAction.NONE
            "enter" -> config.actionFor(SwipeConfig.SLOT_ENTER_UP) != SwipeAction.NONE
            else -> config.actionFor(keyName) != SwipeAction.NONE
        }
    }

    private fun matchSwipeAction(
        config: SwipeConfig,
        keyName: String,
        dx: Float,
        dy: Float,
        thresholdPx: Float
    ): SwipeAction {
        val isDown = dy >= thresholdPx && dy > abs(dx) * 1.15f
        val isUp = dy <= -thresholdPx && (-dy) > abs(dx) * 1.15f

        return when (keyName) {
            "space" -> when {
                isUp -> config.actionFor(SwipeConfig.SLOT_SPACE_UP)
                isDown -> config.actionFor(SwipeConfig.SLOT_SPACE_DOWN)
                else -> SwipeAction.NONE
            }
            "enter" -> if (isUp) config.actionFor(SwipeConfig.SLOT_ENTER_UP) else SwipeAction.NONE
            else -> if (isDown) config.actionFor(keyName) else SwipeAction.NONE
        }
    }

    private fun resolvePressedKey(view: View, event: MotionEvent): String? {
        val keyItem = try {
            getActionButtonMethod?.invoke(view) ?: hitTestMethod?.invoke(view, event, false)
        } catch (_: Throwable) {
            null
        } ?: return null

        val keyData = try {
            keyDataMethod?.invoke(keyItem) ?: keyDataField?.get(keyItem)
        } catch (_: Throwable) {
            null
        } ?: return null

        val id = try {
            keyDataGetIdMethod?.invoke(keyData) as? String
        } catch (_: Throwable) {
            null
        }

        if (!id.isNullOrEmpty()) {
            if (id.equals("space", ignoreCase = true)) return "space"
            if (id.equals("enter", ignoreCase = true)) return "enter"
            LETTER_ID_REGEX.matchEntire(id)?.let { m ->
                return m.groupValues[1].lowercase()
            }
        }

        val mainText = try {
            keyDataGetMainTextMethod?.invoke(keyData) as? String
        } catch (_: Throwable) {
            null
        }
        if (mainText != null && mainText.length == 1) {
            val ch = mainText[0]
            if (ch in 'a'..'z' || ch in 'A'..'Z') {
                return ch.lowercaseChar().toString()
            }
        }
        return null
    }

    private fun isPasswordField(info: EditorInfo?): Boolean {
        if (info == null) return false
        val inputClass = info.inputType and InputType.TYPE_MASK_CLASS
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        return when (inputClass) {
            InputType.TYPE_CLASS_TEXT -> variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    private fun loadClassOrNull(cl: ClassLoader, name: String): Class<*>? = try {
        Class.forName(name, false, cl)
    } catch (_: Throwable) {
        null
    }

    private fun findMethodUpwards(cls: Class<*>, name: String, vararg params: Class<*>): Method? {
        var cur: Class<*>? = cls
        while (cur != null && cur != Any::class.java) {
            try {
                return cur.getDeclaredMethod(name, *params).apply { isAccessible = true }
            } catch (_: NoSuchMethodException) {
                cur = cur.superclass
            }
        }
        return null
    }

    private fun logI(msg: String) = module.log(Log.INFO, TAG, msg)
    private fun logW(msg: String) = module.log(Log.WARN, TAG, msg)
}
