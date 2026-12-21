# TikTok 自律（TikTokFocus）

[English](README.md) | **简体中文**

一个用于 TikTok 的 LSPosed / Xposed 自律模块，用纯黑遮罩和焦点门控静音挡住首页刷不停的推荐流；顶部搜索、收件箱私信、个人主页，以及从搜索或私信点开的单个视频都照常使用。

## 功能

- **纯黑遮罩与零漏音**：AMOLED 纯黑（`#000000`）本地遮挡 For You、Following（可热切换放行，默认关闭）、Friends、Shop、LIVE、STEM 与 Explore 频道流，冷启动同样完整显示底部导航栏；底层播放器与 AudioTrack 多层焦点门控静音，冷启动不漏音，切入非首页页面立刻恢复出声。
- **限时放风 / 永久屏蔽**：默认单次放风 15 分钟（弹窗提供 5 / 10 / 15 分钟与自定义，默认上限 30 分钟），结束后强制锁定 2 小时，支持随时提前结束；亦可开启「永久屏蔽模式」彻底移除放风入口。
- **可选约束与底栏精简**：支持每日总配额、夜间/专注宵禁与底部导航栏精简（独立隐藏 Friends / Shop / `+` / Inbox，均默认关闭，永远保留 Home 与 Profile；隐藏当前所在标签自动切回 Home）。
- **轻量原生体验与可配置日志**：Material 3 设置界面、中英双语切换，基于 LSPosed `XSharedPreferences` 免重启直读同步（无需自启动权限），内置可配置日志策略（关闭 / 仅错误 / 完整诊断及条数上限）。

## 使用

1. 前往 [Releases](../../releases) 下载安装 APK。
2. 在 LSPosed 启用模块，作用域仅勾选 **TikTok**（支持 `com.zhiliaoapp.musically` 与 `com.ss.android.ugc.trill`）。
3. 彻底退出并重新打开 TikTok 即可生效。

## 编译

需要 JDK 17+ 与 Android SDK（API 35）：

```bash
./gradlew testDebugUnitTest assembleDebug
```

## 说明与协议

- 支持 Android 8.1 至 17、LSPosed v1.9 至 v2.x，基于国际版 TikTok `47.9.3` 实机结构适配。
- 个人开源工具，与 ByteDance / TikTok 官方无任何关联；无联网、无数据收集，仅供个人数字健康使用。
- 开源协议：[GPL-3.0](LICENSE)
