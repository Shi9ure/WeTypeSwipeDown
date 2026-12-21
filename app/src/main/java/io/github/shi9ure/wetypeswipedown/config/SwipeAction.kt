package io.github.shi9ure.wetypeswipedown.config

enum class SwipeAction(
    val id: String,
    val labelZh: String,
    val shortBadge: String
) {
    NONE("none", "无", ""),
    SELECT_ALL("select_all", "全选", "全选"),
    CUT("cut", "剪切", "剪切"),
    COPY("copy", "复制", "复制"),
    PASTE("paste", "粘贴", "粘贴"),
    SWITCH_CN_EN("switch_cn_en", "切换中英文", "中英"),
    UNDO("undo", "撤销", "撤销"),
    REDO("redo", "重做", "重做"),
    CLEAR("clear", "清空输入框", "清空"),
    HIDE_KEYBOARD("hide_keyboard", "收起键盘", "收起"),
    SWITCH_IME("switch_ime", "切换输入法", "切法"),
    LINE_START("line_start", "光标移至行首", "行首"),
    LINE_END("line_end", "光标移至行尾", "行尾"),
    CURSOR_LEFT("cursor_left", "光标左移", "←"),
    CURSOR_RIGHT("cursor_right", "光标右移", "→"),
    ENTER("enter", "换行 / 发送", "换行"),
    EMOJI_PANEL("emoji_panel", "表情面板", "表情"),
    NUMBER_KEYBOARD("number_keyboard", "数字键盘", "数字"),
    SYMBOL_KEYBOARD("symbol_keyboard", "符号键盘", "符号"),
    VOICE_INPUT("voice_input", "语音输入", "语音");

    companion object {
        private val byId = entries.associateBy { it.id }

        fun fromId(id: String?): SwipeAction = if (id == null) NONE else (byId[id] ?: NONE)
    }
}
