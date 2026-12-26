# WiFi 交互增强 · HyperOS 4

**[下载 v1.0.0 APK](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/releases/download/v1.0.0/HyperOSWiFiEnhance-v1.0.0.apk)** · [更新记录与校验值](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/releases/tag/v1.0.0) · [所有版本](https://github.com/RedSTARO/HyperOSWiFiEnhance_LSPosed/releases)

在控制中心点一下已连接的 WLAN，**只断开当前网络，Wi‑Fi 开关保持开启**。想换个网络，长按磁贴就能从列表里选，不用先把 Wi‑Fi 关掉再打开。

这是一个 LSPosed 模块。已在小米 14 Pro（HyperOS 4 / Android 17，简体中文）上测试，需要支持 [libxposed API 102](https://github.com/libxposed/api) 的框架。

## 手势怎么用

| 位置 | 单击 | 长按 |
| --- | --- | --- |
| 控制中心的 WLAN 磁贴 | 已连接时断开当前网络；未连接时照常切换 Wi‑Fi 开关 | 展开 WLAN 面板 |
| 控制中心的 WLAN 面板 | 点已连接的网络即可断开；点其他网络照常连接 | 保留系统原有行为 |
| 设置 → WLAN | 点已连接的网络即可断开 | 长按已连接的网络约半秒，调出系统的分享二维码或登录页 |

长按分享时，手机会轻振一下。弹窗出现后松手，不会再触发断开。想彻底关闭 Wi‑Fi，直接用 WLAN 面板右上角的开关。

在「网络详情」里，IP 地址也改为分行显示：IPv4 排在前面，每个 IPv6 地址单独一行。

## 为什么断开后显示「已关闭自动连接」？

HyperOS 可能在断开后马上连回原来的网络。为避免这种情况，模块会关闭**该网络**的「自动连接」，保留密码。手机仍然可以连接其他已保存的网络。

- **想再连回去**：在「设置 → WLAN」里点一次该网络，模块会尝试重新开启自动连接。这也可能打开你之前手动关闭的自动连接选项。
- **准备停用或卸载**：系统会保存这项设置，卸载模块不会自动还原。需要时，到对应的「网络详情」里重新打开「自动连接」。

## 安装与启用

1. 下载并安装上方的 APK，或[从源码构建](#从源码构建)。在 LSPosed 管理器中启用「WiFi 交互增强」。
2. 确认作用域包含 **系统界面**（`com.android.systemui`）和 **设置**（`com.android.settings`）。不需要勾选其他应用。
3. 打开模块，确认「启用手势增强」已开启。首次安装或更新后，依次点「重启 SystemUI」和「重启设置」。这两个按钮需要 Root 权限，状态栏会短暂消失。
4. 打开「设置 → WLAN」。已连接网络下方出现「单击断开连接，长按分享密码」时，就可以试用新手势了。

如果想恢复原来的手势，关闭「启用手势增强」即可。要完全停用模块，在 LSPosed 中禁用它并重新启动上述两个应用进程。

## 兼容性与反馈

模块依赖 HyperOS 的系统界面和设置应用，部分手势会识别中文的「已连接」提示。其他机型、系统版本和语言环境可能表现不同。模块首页的「Hook 注入：是」只表示曾收到注入报告，不代表两个作用域的所有功能都已生效。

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

`./gradlew :app:assembleRelease` 生成未签名的 `app/build/outputs/apk/release/app-release-unsigned.apk`，需要自行签名才能安装。GitHub 发布版使用独立签名，不能直接覆盖签名不同的调试版或自编译版。

## 开源许可

本项目采用 [MIT 许可证](LICENSE)。模块使用 [libxposed](https://github.com/libxposed) 接入 LSPosed，设置界面使用 [Miuix](https://github.com/compose-miuix-ui/miuix)。
