package io.github.shi9ure.wetypeswipedown.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import io.github.shi9ure.wetypeswipedown.config.SwipeAction
import io.github.shi9ure.wetypeswipedown.config.SwipeConfig

class MainActivity : Activity() {

    private var xposedService: XposedService? = null
    private var activePrefs: SharedPreferences? = null
    private var config: SwipeConfig = SwipeConfig.defaultConfig()

    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusSub: TextView
    private lateinit var switchEnabled: Switch
    private lateinit var switchHaptic: Switch
    private lateinit var switchPwd: Switch
    private lateinit var thresholdValueText: TextView
    private lateinit var thresholdSeekBar: SeekBar
    private val slotValueViews = HashMap<String, TextView>()
    private val keycapContainers = HashMap<String, Pair<TextView, TextView>>()

    private var isDark = false
    private var isRefreshing = false
    private var colorBg = 0
    private var colorCard = 0
    private var colorKey = 0
    private var colorKeyBound = 0
    private var colorText = 0
    private var colorSub = 0
    private var colorAccent = 0xFF07C160.toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        colorBg = if (isDark) 0xFF121212.toInt() else 0xFFF4F6F8.toInt()
        colorCard = if (isDark) 0xFF1E1F22.toInt() else Color.WHITE
        colorKey = if (isDark) 0xFF2B2D31.toInt() else 0xFFEBEEF2.toInt()
        colorKeyBound = if (isDark) 0xFF143D28.toInt() else 0xFFE3F7EC.toInt()
        colorText = if (isDark) 0xFFECEFF4.toInt() else 0xFF1A1C1E.toInt()
        colorSub = if (isDark) 0xFF9AA1AC.toInt() else 0xFF667085.toInt()

        // Fallback local prefs until XposedService binds
        val localPrefs = getSharedPreferences(SwipeConfig.PREFS_GROUP, MODE_PRIVATE)
        activePrefs = localPrefs
        config = SwipeConfig.fromPrefs(localPrefs)

        buildUi()
        refreshUi()

        XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
            override fun onServiceBind(service: XposedService) {
                runOnUiThread {
                    xposedService = service
                    try {
                        val rp = service.getRemotePreferences(SwipeConfig.PREFS_GROUP)
                        activePrefs = rp
                        if (rp.all.isEmpty()) {
                            SwipeConfig.writeToPrefs(rp, config)
                        } else {
                            config = SwipeConfig.fromPrefs(rp)
                            SwipeConfig.writeToPrefs(localPrefs, config)
                        }
                        refreshUi()
                    } catch (_: Throwable) {
                    }
                    updateStatusBanner()
                }
            }

            override fun onServiceDied(service: XposedService) {
                runOnUiThread {
                    if (xposedService === service) {
                        xposedService = null
                        updateStatusBanner()
                    }
                }
            }
        })
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(colorBg)
            isFillViewport = true
            fitsSystemWindows = true
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(20), dp(16), dp(32))
        }
        scroll.addView(root)

        // Header
        root.addView(TextView(this).apply {
            text = "微信输入法下滑手势"
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorText)
        })
        root.addView(TextView(this).apply {
            text = "WeType SwipeDown · 轻量级 26 键下滑 & 空格上滑"
            textSize = 13f
            setTextColor(colorSub)
            setPadding(0, dp(4), 0, dp(16))
        })

        // Status Card
        val statusCard = makeCard()
        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        statusDot = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(10) }
        }
        val statusTextCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusTitle = TextView(this).apply {
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorText)
        }
        statusSub = TextView(this).apply {
            textSize = 12f
            setTextColor(colorSub)
            setPadding(0, dp(2), 0, 0)
        }
        statusTextCol.addView(statusTitle)
        statusTextCol.addView(statusSub)
        statusRow.addView(statusDot)
        statusRow.addView(statusTextCol)
        statusCard.addView(statusRow)
        root.addView(statusCard)

        // General Settings Card
        val generalCard = makeCard()
        generalCard.addView(makeSectionTitle("基础设置"))

        switchEnabled = addSwitchRow(generalCard, "启用 26 键手势", "在中/英文 26 键及双拼键盘生效") { checked ->
            updateConfig(config.copy(enabled = checked))
        }
        switchHaptic = addSwitchRow(generalCard, "触发震动反馈", "手势触发时提供清脆触觉反馈") { checked ->
            updateConfig(config.copy(haptic = checked))
        }
        switchPwd = addSwitchRow(generalCard, "密码框禁用手势", "在密码输入框内自动停用滑动快捷") { checked ->
            updateConfig(config.copy(passwordProtection = checked))
        }

        // Threshold Slider
        val thHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(10), 0, dp(4))
        }
        thHeader.addView(TextView(this).apply {
            text = "滑动触发阈值"
            textSize = 15f
            setTextColor(colorText)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        thresholdValueText = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(colorAccent)
        }
        thHeader.addView(thresholdValueText)
        generalCard.addView(thHeader)

        thresholdSeekBar = SeekBar(this).apply {
            max = SwipeConfig.MAX_THRESHOLD_DP - SwipeConfig.MIN_THRESHOLD_DP
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                    val value = SwipeConfig.MIN_THRESHOLD_DP + progress
                    thresholdValueText.text = "$value dp"
                    if (fromUser) {
                        updateConfig(config.copy(thresholdDp = value))
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        }
        generalCard.addView(thresholdSeekBar)
        root.addView(generalCard)

        // Special Keys Card
        val specialCard = makeCard()
        specialCard.addView(makeSectionTitle("功能键手势"))
        addSpecialSlotRow(specialCard, SwipeConfig.SLOT_SPACE_UP, "空格 · 上滑", "推荐：切换中英文")
        addSpecialSlotRow(specialCard, SwipeConfig.SLOT_SPACE_DOWN, "空格 · 下滑", "可选快捷动作")
        addSpecialSlotRow(specialCard, SwipeConfig.SLOT_ENTER_UP, "回车 · 上滑", "可选快捷动作")
        root.addView(specialCard)

        // 26-key Visual QWERTY Board Card
        val qwertyCard = makeCard()
        qwertyCard.addView(makeSectionTitle("26 键下滑绑定（点击任意字母修改）"))
        val boardContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(6), 0, dp(4))
        }
        for ((rowIndex, rowKeys) in SwipeConfig.QWERTY_ROWS.withIndex()) {
            val rowView = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                val sidePad = when (rowIndex) {
                    1 -> dp(12)
                    2 -> dp(24)
                    else -> 0
                }
                setPadding(sidePad, dp(3), sidePad, dp(3))
            }
            for (k in rowKeys) {
                val cap = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    layoutParams = LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                        setMargins(dp(2), dp(2), dp(2), dp(2))
                    }
                    setOnClickListener { showActionPicker(k, "按键 ${k.uppercase()} 下滑动作") }
                }
                val letterTv = TextView(this).apply {
                    text = k.uppercase()
                    textSize = 14f
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextColor(colorText)
                }
                val badgeTv = TextView(this).apply {
                    textSize = 9f
                    gravity = Gravity.CENTER
                    setTextColor(colorAccent)
                    maxLines = 1
                }
                cap.addView(letterTv)
                cap.addView(badgeTv)
                keycapContainers[k] = Pair(letterTv, badgeTv)
                rowView.addView(cap)
            }
            boardContainer.addView(rowView)
        }
        qwertyCard.addView(boardContainer)
        root.addView(qwertyCard)

        // Reset Button
        val resetBtn = Button(this).apply {
            text = "恢复默认配置（Z全选 / X剪切 / C复制 / V粘贴 / 空格上滑切中英）"
            textSize = 13f
            isAllCaps = false
            setTextColor(colorText)
            background = makeRoundBg(colorCard, dp(12).toFloat())
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(4) }
            setOnClickListener {
                updateConfig(SwipeConfig.defaultConfig())
                refreshUi()
                Toast.makeText(this@MainActivity, "已恢复默认配置", Toast.LENGTH_SHORT).show()
            }
        }
        root.addView(resetBtn)

        setContentView(scroll)
    }

    private fun refreshUi() {
        isRefreshing = true
        updateStatusBanner()
        switchEnabled.isChecked = config.enabled
        switchHaptic.isChecked = config.haptic
        switchPwd.isChecked = config.passwordProtection
        thresholdSeekBar.progress = (config.thresholdDp - SwipeConfig.MIN_THRESHOLD_DP)
            .coerceIn(0, SwipeConfig.MAX_THRESHOLD_DP - SwipeConfig.MIN_THRESHOLD_DP)
        thresholdValueText.text = "${config.thresholdDp} dp"
        isRefreshing = false

        for (slot in listOf(SwipeConfig.SLOT_SPACE_UP, SwipeConfig.SLOT_SPACE_DOWN, SwipeConfig.SLOT_ENTER_UP)) {
            val action = config.actionFor(slot)
            slotValueViews[slot]?.apply {
                text = action.labelZh
                setTextColor(if (action == SwipeAction.NONE) colorSub else colorAccent)
            }
        }

        for (k in SwipeConfig.ALL_LETTER_KEYS) {
            val pair = keycapContainers[k] ?: continue
            val action = config.actionFor(k)
            val parent = pair.first.parent as View
            parent.background = makeRoundBg(
                if (action == SwipeAction.NONE) colorKey else colorKeyBound,
                dp(8).toFloat()
            )
            pair.second.text = action.shortBadge
            pair.second.visibility = if (action == SwipeAction.NONE) View.GONE else View.VISIBLE
        }
    }

    private fun updateStatusBanner() {
        val svc = xposedService
        if (svc != null) {
            statusDot.background = makeRoundBg(colorAccent, dp(5).toFloat())
            statusTitle.text = "模块已激活 · ${svc.frameworkName} ${svc.frameworkVersion}"
            val inScope = try {
                svc.scope.contains("com.tencent.wetype")
            } catch (_: Throwable) {
                true
            }
            statusSub.text = if (inScope) {
                "已勾选微信输入法作用域，修改设置实时生效"
            } else {
                "请在框架管理器中勾选「微信输入法」并重启输入法"
            }
        } else {
            statusDot.background = makeRoundBg(0xFFEF4444.toInt(), dp(5).toFloat())
            statusTitle.text = "未连接到 Xposed 框架服务"
            statusSub.text = "请在 Vector / LSPosed (API 101+) 中启用本模块并勾选微信输入法"
        }
    }

    private fun showActionPicker(slotKey: String, title: String) {
        val actions = SwipeAction.entries
        val labels = actions.map { it.labelZh }.toTypedArray()
        val currentIdx = actions.indexOf(config.actionFor(slotKey)).coerceAtLeast(0)

        AlertDialog.Builder(this)
            .setTitle(title)
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                val chosen = actions[which]
                val newMap = config.bindings.toMutableMap()
                if (chosen == SwipeAction.NONE) {
                    newMap.remove(slotKey)
                } else {
                    newMap[slotKey] = chosen
                }
                updateConfig(config.copy(bindings = newMap))
                refreshUi()
                dialog.dismiss()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun updateConfig(newConfig: SwipeConfig) {
        config = newConfig
        activePrefs?.let { SwipeConfig.writeToPrefs(it, newConfig) }
        val localPrefs = getSharedPreferences(SwipeConfig.PREFS_GROUP, MODE_PRIVATE)
        if (activePrefs !== localPrefs) {
            SwipeConfig.writeToPrefs(localPrefs, newConfig)
        }
    }

    private fun makeCard(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = makeRoundBg(colorCard, dp(16).toFloat())
        setPadding(dp(16), dp(14), dp(16), dp(14))
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(12) }
    }

    private fun makeSectionTitle(title: String): TextView = TextView(this).apply {
        text = title
        textSize = 13f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(colorAccent)
        setPadding(0, 0, 0, dp(8))
    }

    private fun addSwitchRow(
        parent: LinearLayout,
        title: String,
        subtitle: String,
        onChanged: (Boolean) -> Unit
    ): Switch {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, dp(8))
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(colorText)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(colorSub)
        })
        val sw = Switch(this).apply {
            setOnCheckedChangeListener { _, isChecked ->
                if (!isRefreshing) onChanged(isChecked)
            }
        }
        row.addView(textCol)
        row.addView(sw)
        parent.addView(row)
        return sw
    }

    private fun addSpecialSlotRow(
        parent: LinearLayout,
        slotKey: String,
        title: String,
        subtitle: String
    ) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(10), 0, dp(10))
            setOnClickListener { showActionPicker(slotKey, title) }
        }
        val textCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        textCol.addView(TextView(this).apply {
            text = title
            textSize = 15f
            setTextColor(colorText)
        })
        textCol.addView(TextView(this).apply {
            text = subtitle
            textSize = 12f
            setTextColor(colorSub)
        })
        val valTv = TextView(this).apply {
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            setPadding(dp(8), 0, 0, 0)
        }
        slotValueViews[slotKey] = valTv
        row.addView(textCol)
        row.addView(valTv)
        parent.addView(row)
    }

    private fun makeRoundBg(color: Int, radiusPx: Float): GradientDrawable = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusPx
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density + 0.5f).toInt()
}
