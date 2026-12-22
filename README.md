# 简连

简连把安卓手机连接到当前 Windows 电脑上的 ChatGPT 桌面窗口，支持跨网连接、远程续聊、查看进度、只读模式、暂停和解除设备绑定。电脑端以 Codex 插件形式安装。

## 一键安装

电脑需要 Windows x64、ChatGPT 桌面端和可用的 `codex` 命令。Windows 发布包自带 .NET 与 Java 运行时。手机需要 Android 8 或更高版本。

在 PowerShell 中运行以下命令，下载校验后的最新 Windows 包并安装到当前用户的 `%LOCALAPPDATA%\Jianlian\versions`。

```powershell
irm https://raw.githubusercontent.com/Mutingjianyan123/soldhub/main/install.ps1 | iex
```

也可以从 [发布页](https://github.com/Mutingjianyan123/soldhub/releases/latest) 下载 Windows ZIP，解压到固定目录后双击 `install.cmd`。手动安装后请保留该目录。手机端从同一发布页下载 APK 安装。

安装后新建本地 Codex 对话，选择「简连 · 连接手机」并输入「连接手机」。在电脑本机面板选择要共享的窗口、开启连接，再用安卓简连应用扫码绑定。首次连接建议使用只读模式。

共享范围是所选的整个 ChatGPT 窗口。电脑需联网并保持唤醒和解锁。二维码和一次性配对码只在本机扫码流程中使用，不要发到聊天中。更多连接、停止与设备管理说明见 [使用说明](docs/使用说明.md)。

## 从源码构建

桌面端需要 Windows 与 .NET 8 SDK。QRCoder 由 NuGet 自动还原。

```powershell
dotnet build .\desktop\Jianlian.csproj -c Release
dotnet run --project .\tests\Jianlian.Tests.csproj -c Release
python .\tests\check_manifests.py
powershell -NoProfile -File .\tests\check_installer.ps1
```

构建完整 Windows 包还需要 JDK 21，并设置 `JAVA_HOME`。以下脚本从 Maven Central 下载网络依赖，构建桌面端与中继组件，然后打包运行时。

```powershell
.\tools\build-windows.ps1
.\tools\package.ps1 -WindowsOnly
```

GitHub Actions 中的 **Build Windows package** 工作流也可手动运行，完成后在该次运行的 Artifacts 下载 ZIP 和校验文件。CI 会验证桌面端、插件清单和安装流程。

安卓端沿用现有 `tools/build-android.ps1` 构建流程，需要按 `tools/env.ps1` 指定的目录准备 Android 36 平台、构建工具、ZXing 和网络依赖。首次构建不会自动安装整套 SDK。安卓签名密钥保存在 `.keys`，Windows 用户数据与该目录均不提交。后续升级 APK 必须继续使用原签名密钥。

## 项目目录

- `desktop` 是 Windows 授权面板、MCP 服务和窗口交互代码。
- `android` 是安卓应用源码。
- `network` 是跨网中继代码。
- `plugin` 是插件清单、资源和安装脚本，编译产物随发布包分发。
- `tests` 和 `tools` 包含验证、构建与打包脚本。

许可证沿用仓库现有 [LICENSE](LICENSE)，第三方组件保留各自许可证，见 [第三方声明](THIRD_PARTY_NOTICES.md)。
