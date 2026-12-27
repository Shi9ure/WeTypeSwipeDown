# WeType SwipeDown（微信输入法下滑手势）

一个轻量、面向 **微信输入法（WeType）4.0.2+** 的开源 Xposed 模块（`libxposed API 101 / 102`），专注于提供 **26 键下滑快捷键** 与 **空格上滑 / 下滑 / 回车上滑** 手势。

> 为什么写这个模块？
> 某些全功能美化模块在微信输入法 4.0.2+ 上因 Hook `ResourcesImpl.getValue` 导致 `libandroidfw.so` 段错误崩溃。如果你只想要轻量稳定的下滑快捷手势，本模块**完全不 Hook 资源系统**，仅在自绘 26 键键盘上拦截触摸手势，可与 `WeType_UI_Enhanced` 等其他模块和平共存。

## 从 1.0.0 升级

1.0.0 的各次 CI 构建使用了不同的临时签名。升级到 1.0.1 前，请先记录自定义键位和阈值，卸载旧版**手势模块**，再按下方步骤安装、启用并恢复设置。无需卸载微信输入法或清理词库。1.0.1 起正式版使用固定签名。

## 功能特性

- **26 键下滑快捷键**：默认预置 `Z = 全选`、`X = 剪切`、`C = 复制`、`V = 粘贴`，支持自定义任意字母键 `A–Z`。
- **功能键手势**：支持 `空格上滑`（默认：**原生切换中英文**）、`空格下滑`、`回车上滑`。
- **全 QWERTY 布局兼容**：同时覆盖中文全拼 26 键、英文 26 键、双拼 26 键、五笔 26 键，以及平板分体键盘 / 横屏 / 悬浮键盘。
- **不干扰原有手势**：自动保护双指快速打字、空格左右滑动移动光标、以及长按语音输入。
- **跨版本防失效**：通过未混淆类（`WxHldService`、`S2ChineseQwertyKeyboard`、`KeyData`）与方法签名动态解析目标类，不硬编码混淆名，无需 DexKit。
- **实时热生效**：基于 `libxposed` `RemotePreferences`，在设置页修改键位或阈值后无需重启输入法即可生效。

## 支持绑定的动作

| 类别 | 可选动作 |
| :--- | :--- |
| 编辑操作 | 全选、剪切、复制、粘贴、撤销、重做、清空输入框 |
| 光标与输入 | 光标移至行首、光标移至行尾、光标左移、光标右移、换行 / 发送 |
| 微信输入法原生 | 切换中英文、表情面板、数字键盘、符号键盘、语音输入 |
| 系统控制 | 收起键盘、切换输入法 |

## 环境要求

- Android 9+（已实测 Android 17 / ColorOS 17）
- 微信输入法（`com.tencent.wetype`）4.0.2+
- 支持 `libxposed API 101 / 102` 的框架（如 **Vector**、**JingMatrix LSPosed**）

## 安装与使用

1. 前往 [Releases](https://github.com/Shi9ure/WeTypeSwipeDown/releases) 下载最新 APK 并安装。
2. 在 Vector / LSPosed 管理器中启用 **微信输入法下滑手势**，并勾选作用域 **微信输入法（`com.tencent.wetype`）**。
3. 强行停止微信输入法后重新调出键盘即可生效。
4. 打开模块自带设置页，可自由调整任意键位绑定、滑动阈值（默认 `20 dp`）、震动反馈与密码框保护。

## 手势失效时的检查

微信输入法可能在应用启动时通过 Tinker 更换类加载器，商店版本号仍保持不变。1.0.1 在实际的 `WxHldService` 创建时解析键盘类，按类对象去重。保留输入法自己的热补丁即可。空格上滑也会按当前键盘选择原生切换动作，中文和英文可双向切换。

1. 先检查模块开关、作用域和键位绑定，再重启输入法进程。用 `adb logcat -s WeTypeSwipeDown` 查看启动记录。若模块日志可见，`IME loader=` 中的 `changed=true` 表示服务更换过类加载器。也可在键盘进程启动时查看 `adb logcat -s Tinker.TinkerDexLoader Tinker.ClassLoaderAdder`，对比补丁加载前后的类加载器。仅有模块加载记录时，请继续做手势实测。
2. 在空白笔记中输入测试文字。默认绑定下，Z 下滑应全选，C 下滑复制，X 下滑剪切，V 下滑还原。测试会改写剪贴板，请先保存重要内容。
3. 空格上滑应切换中英文，再滑一次切回。4.0.2 上使用 `26` 进入英文，使用 `8` 从英文返回。布局文件里的 `7` 和 `8` 走同一个处理分支，直接把 `7` 当成进入英文的指令会导致部分配置下无法切换。轻点 Z 应保留正常按键行为。重新调出键盘，确认每次手势只执行一次。

## 构建与发布

使用 JDK 17、Gradle 8.13 和 Android SDK 36。运行 `gradle assembleDebug` 进行本地调试。正式包使用 `gradle assembleRelease`，通过环境变量传入 `KEYSTORE_PATH`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`（默认 `release`）和 `KEY_PASSWORD`（默认与密钥库密码相同）。

未配置密钥时 Release 构建只输出未签名 APK。GitHub Actions 仅在推送版本标签且已配置固定签名 Secrets 时自动发布。手动发布请上传已验证签名的同一份 APK。

## License

This repository is licensed under the **[MIT + NO CLAUDE License (MITNC-1.0)](LICENSE)** (`SPDX-License-Identifier: LicenseRef-MITNC-1.0`), following [the-shop/mitnc](https://github.com/the-shop/mitnc).
