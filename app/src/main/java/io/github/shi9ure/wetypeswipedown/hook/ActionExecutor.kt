package io.github.shi9ure.wetypeswipedown.hook

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import io.github.shi9ure.wetypeswipedown.config.SwipeAction
import java.lang.reflect.Method

object ActionExecutor {

    // WeType native function codes from com.tencent.wetype.plugin.hld.key.d.O(int, Object)
    private const val WETYPE_FN_ENTER = 2
    private const val WETYPE_FN_HIDE_KEYBOARD = 9
    private const val WETYPE_FN_NUMBER_KEYBOARD = 14
    private const val WETYPE_FN_SYMBOL_KEYBOARD = 15
    private const val WETYPE_FN_EMOJI_PANEL = 22
    private const val WETYPE_FN_VOICE_INPUT = 25
    // On WeType 4.0.2, code 26 opens English. The English layout's
    // enSwitch (8) returns to the preferred IME layout. chSwitch (7)
    // shares that return path and can leave a Chinese keyboard unchanged.
    private const val WETYPE_FN_TO_ENGLISH = 26
    private const val WETYPE_FN_FROM_ENGLISH = 8
    private const val ENGLISH_QWERTY =
        "com.tencent.wetype.plugin.hld.keyboard.selfdraw.S3EnglishQwertyKeyboard"

    fun execute(
        action: SwipeAction,
        keyboardView: View,
        imeService: InputMethodService?,
        getActionListenerMethod: Method?,
        listenerDispatchMethod: Method?,
        log: (String) -> Unit
    ) {
        if (action == SwipeAction.NONE) return
        val ic = imeService?.currentInputConnection

        when (action) {
            SwipeAction.NONE -> Unit

            SwipeAction.SELECT_ALL -> {
                if (ic != null) {
                    ic.finishComposingText()
                    ic.performContextMenuAction(android.R.id.selectAll)
                }
            }

            SwipeAction.CUT -> {
                ic?.performContextMenuAction(android.R.id.cut)
            }

            SwipeAction.COPY -> {
                ic?.performContextMenuAction(android.R.id.copy)
            }

            SwipeAction.PASTE -> {
                if (ic != null) {
                    ic.finishComposingText()
                    ic.performContextMenuAction(android.R.id.paste)
                }
            }

            SwipeAction.UNDO -> {
                if (ic != null) {
                    ic.finishComposingText()
                    val ok = ic.performContextMenuAction(android.R.id.undo)
                    if (!ok) {
                        sendKeyCombo(ic, KeyEvent.KEYCODE_Z, KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON)
                    }
                }
            }

            SwipeAction.REDO -> {
                if (ic != null) {
                    ic.finishComposingText()
                    val ok = ic.performContextMenuAction(android.R.id.redo)
                    if (!ok) {
                        sendKeyCombo(
                            ic,
                            KeyEvent.KEYCODE_Z,
                            KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
                        )
                    }
                }
            }

            SwipeAction.CLEAR -> {
                if (ic != null) {
                    ic.finishComposingText()
                    ic.performContextMenuAction(android.R.id.selectAll)
                    ic.commitText("", 1)
                }
            }

            SwipeAction.SWITCH_CN_EN -> {
                // Inspect the active view each time. WeType can also change
                // layouts itself, so a module-side toggle would get out of sync.
                val english = generateSequence<Class<*>>(keyboardView.javaClass) { it.superclass }
                    .any { it.name == ENGLISH_QWERTY }
                val code = if (english) WETYPE_FN_FROM_ENGLISH else WETYPE_FN_TO_ENGLISH
                dispatchWeTypeFunction(keyboardView, getActionListenerMethod, listenerDispatchMethod, code, log)
            }

            SwipeAction.EMOJI_PANEL -> {
                dispatchWeTypeFunction(keyboardView, getActionListenerMethod, listenerDispatchMethod, WETYPE_FN_EMOJI_PANEL, log)
            }

            SwipeAction.NUMBER_KEYBOARD -> {
                dispatchWeTypeFunction(keyboardView, getActionListenerMethod, listenerDispatchMethod, WETYPE_FN_NUMBER_KEYBOARD, log)
            }

            SwipeAction.SYMBOL_KEYBOARD -> {
                dispatchWeTypeFunction(keyboardView, getActionListenerMethod, listenerDispatchMethod, WETYPE_FN_SYMBOL_KEYBOARD, log)
            }

            SwipeAction.VOICE_INPUT -> {
                dispatchWeTypeFunction(keyboardView, getActionListenerMethod, listenerDispatchMethod, WETYPE_FN_VOICE_INPUT, log)
            }

            SwipeAction.HIDE_KEYBOARD -> {
                if (imeService != null) {
                    imeService.requestHideSelf(0)
                } else {
                    dispatchWeTypeFunction(keyboardView, getActionListenerMethod, listenerDispatchMethod, WETYPE_FN_HIDE_KEYBOARD, log)
                }
            }

            SwipeAction.SWITCH_IME -> {
                val ctx = imeService ?: keyboardView.context
                val imm = ctx.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                imm?.showInputMethodPicker()
            }

            SwipeAction.LINE_START -> {
                if (ic != null) {
                    ic.finishComposingText()
                    sendKey(ic, KeyEvent.KEYCODE_MOVE_HOME)
                }
            }

            SwipeAction.LINE_END -> {
                if (ic != null) {
                    ic.finishComposingText()
                    sendKey(ic, KeyEvent.KEYCODE_MOVE_END)
                }
            }

            SwipeAction.CURSOR_LEFT -> {
                if (ic != null) {
                    ic.finishComposingText()
                    sendKey(ic, KeyEvent.KEYCODE_DPAD_LEFT)
                }
            }

            SwipeAction.CURSOR_RIGHT -> {
                if (ic != null) {
                    ic.finishComposingText()
                    sendKey(ic, KeyEvent.KEYCODE_DPAD_RIGHT)
                }
            }

            SwipeAction.ENTER -> {
                val dispatched = dispatchWeTypeFunction(
                    keyboardView,
                    getActionListenerMethod,
                    listenerDispatchMethod,
                    WETYPE_FN_ENTER,
                    log
                )
                if (!dispatched && ic != null) {
                    ic.finishComposingText()
                    sendKey(ic, KeyEvent.KEYCODE_ENTER)
                }
            }
        }
    }

    private fun dispatchWeTypeFunction(
        keyboardView: View,
        getActionListenerMethod: Method?,
        listenerDispatchMethod: Method?,
        functionCode: Int,
        log: (String) -> Unit
    ): Boolean {
        if (getActionListenerMethod == null || listenerDispatchMethod == null) {
            log("WeType action listener reflection unavailable for code=$functionCode")
            return false
        }
        return try {
            val listener = getActionListenerMethod.invoke(keyboardView) ?: return false
            listenerDispatchMethod.invoke(listener, functionCode)
            true
        } catch (t: Throwable) {
            log("dispatchWeTypeFunction($functionCode) failed: ${t.message}")
            false
        }
    }

    private fun sendKey(ic: InputConnection, keyCode: Int) {
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0))
    }

    private fun sendKeyCombo(ic: InputConnection, keyCode: Int, metaState: Int) {
        val now = SystemClock.uptimeMillis()
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, metaState))
        ic.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, metaState))
    }
}
