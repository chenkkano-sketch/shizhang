# 拾账

拾账是一款 Android 记账应用，支持收支和转账记录、多账本、多币种账户、预算、统计报表与本地备份。应用内提供示例账本，可以直接体验常用功能。

## 在 Windows 上构建

准备 JDK 17 或更新版本、Android SDK Platform 36 或更新版本，以及 Android SDK Build Tools。在项目根目录运行：

```powershell
.\build-android.ps1
```

如需指定安装位置，可传入 `-SdkRoot` 和 `-JdkRoot`。生成的 APK 位于 `build/shizhang-debug.apk`，使用本地调试密钥签名。应用支持 Android 8.0 及以上版本。
