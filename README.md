# WiFi 交互增强 · HyperOS 4

**[下载 v1.1.0 APK](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/releases/download/v1.1.0/HyperOSWiFiEnhance-v1.1.0.apk)** · [更新记录与校验值](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/releases/tag/v1.1.0) · [所有版本](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/releases)

在控制中心点一下已连接的 WLAN，**只断开当前网络，Wi‑Fi 开关保持开启**。想换个网络，长按磁贴就能从列表里选，不用先把 Wi‑Fi 关掉再打开。

这是一个 LSPosed 模块。已在小米 14 Pro（HyperOS 4 / Android 17，简体中文）上测试，需要支持 [libxposed API 102](https://github.com/libxposed/api) 的框架。

<p align="center">
  <img src="docs/images/dashboard-light.png" alt="浅色模式：模块已激活，四项增强均已开启" width="42%">
  &nbsp;&nbsp;
  <img src="docs/images/dashboard-dark.png" alt="深色模式：系统界面和设置均已加载" width="42%">
</p>

## 按自己的习惯设置

从 v1.1.0 开始，首页的「增强选项」可以分别控制「控制中心单击断开」「WLAN 列表手势」「断开后不自动重连」和「IP 地址分行显示」。例如，想保留系统原来的单击分享密码，只需关闭「WLAN 列表手势」，控制中心仍然可以单击断开。

四项默认开启。关闭总开关会暂停所有增强，但保留分项选择。「外观」可选跟随系统、浅色或深色。点右上角的问号可以查看使用说明。

当前源码已接入 RedSTAR 管理器 v1 协议（上方旧版 APK 不含此接口）。安装同签名管理器后可以直接修改上述选项，沿用原有配置与刷新通知。可在「更多 → 显示桌面图标」隐藏或恢复图标；隐藏后仍可从 RedSTAR 或 LSPosed 的模块设置打开。其他签名无法经管理接口读写，原宿主接口保持只读。

## 手势怎么用

| 位置 | 单击 | 长按 |
| --- | --- | --- |
| 控制中心的 WLAN 磁贴 | 已连接时断开当前网络；未连接时照常切换 Wi‑Fi 开关 | 展开 WLAN 面板 |
| 控制中心的 WLAN 面板 | 点已连接的网络即可断开；点其他网络照常连接 | 保留系统原有行为 |
| 设置 → WLAN | 点已连接的网络即可断开 | 长按已连接的网络约半秒，调出系统的分享二维码或登录页 |

长按分享时，手机会轻振一下。弹窗出现后松手，不会再触发断开。想彻底关闭 Wi‑Fi，直接用 WLAN 面板右上角的开关。

在「网络详情」里，IP 地址也改为分行显示：IPv4 排在前面，每个 IPv6 地址单独一行。

## 手动断开后，什么时候会再连接？

当前源码开启「断开后不自动重连」时，点已连接的网络会让系统暂停选择**这个网络**。WLAN 列表和网络详情显示「已手动断开，自动连接暂停至下次手动连接」。Wi‑Fi 保持开启，其他已保存网络照常可用。

- **恢复连接**：在「设置 → WLAN」或控制中心的 WLAN 面板点该网络。系统会在手动连接时解除暂停，不需要改动「自动连接」开关。原本关闭自动连接的网络只显示「已手动断开」，重连后仍保持关闭。
- **关闭此项**：以后的断开操作不再暂停自动连接。之前已暂停的网络仍可手动连接，即使停用模块也不需要修改开关。
- **从旧版升级**：上方 v1.1.0 发布版会直接关闭「自动连接」。新版无法区分旧版改动和你主动关闭的开关，不会擅自打开。需要时请在对应网络详情里手动开启一次。

## 安装与启用

1. 下载并安装上方的 APK，或[从源码构建](#从源码构建)。在 LSPosed 管理器中启用「WiFi 交互增强」。
2. 确认作用域包含 **系统界面**（`com.android.systemui`）和 **设置**（`com.android.settings`）。不需要勾选其他应用。
3. 打开模块，确认「启用手势增强」已开启。首次安装或更新后，在「作用域管理」中依次点「重启系统界面」和「重启设置」并确认。这两个操作需要 Root 权限，状态栏会短暂消失。
4. 点首页的「WLAN 设置」打开系统设置，再返回模块。点顶部状态卡可以查看两个作用域各自的加载情况。修改分项开关通常不必重启进程；已打开的系统页面可能需要重新进入。

如果想恢复原来的手势，关闭「启用手势增强」即可。要完全停用模块，在 LSPosed 中禁用它并重新启动上述两个应用进程。

## 兼容性与反馈

模块依赖 HyperOS 的系统界面和设置应用，部分手势会识别中文的「已连接」提示。其他机型、系统版本和语言环境可能表现不同。

首页在返回前台和手动刷新时查询两个应用的主进程。「模块已激活」表示两边都响应并报告加载完成，不代表每种手势都已经实测。若「设置」显示「未响应」，可能只是进程已被系统回收，先打开一次 WLAN 设置再返回即可。若系统界面未响应，请检查 LSPosed 作用域并重启系统界面。

首页只展示 WLAN 的开关和连接状态，不读取网络名称，也不申请定位权限。「关于模块 → 复制诊断信息」只会复制机型、系统版本、模块版本和加载状态，不会自动上传。

遇到问题，请在 [Issues](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/issues) 写明机型、系统完整版本、系统语言、LSPosed 版本，以及在哪个页面做了什么操作。可用以下命令查看模块日志：

```sh
adb logcat -s WifiEnhance
```

日志可能含有网络名称。提交前请隐去网络名称、IP 地址等个人信息，不要上传密码或分享二维码。

## 从源码构建

准备 JDK 21、Android SDK Platform 37 和 Build-Tools 37.0.0。设置 `ANDROID_HOME`，或在本地 `local.properties` 中指定 `sdk.dir`。仓库已附带 Gradle Wrapper，无需单独安装 Gradle。

```sh
git clone https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed.git
cd HyperOSWiFiEnhance_LSPosed
./gradlew :app:assembleDebug
```

Windows 下使用 `gradlew.bat :app:assembleDebug`。生成的 APK 位于 `app/build/outputs/apk/debug/app-debug.apk`。

运行 `./gradlew :app:test :app:lintDebug :app:lintRelease` 检查选项逻辑和静态分析结果。连接已解锁的测试设备后，运行 `./gradlew :app:connectedDebugAndroidTest` 可检查大字体窄屏、横屏和平板布局。布局测试使用模拟的模块状态，不会切换手机的网络或改动系统显示设置。

`./gradlew :app:assembleRelease` 生成未签名的 `app/build/outputs/apk/release/app-release-unsigned.apk`，需要自行签名才能安装。GitHub 发布版使用独立签名，不能直接覆盖签名不同的调试版或自编译版。

## 开源许可

本项目采用 [MIT 许可证](LICENSE)。模块使用 [libxposed](https://github.com/libxposed) 接入 LSPosed，设置界面使用 [Miuix](https://github.com/compose-miuix-ui/miuix)。
