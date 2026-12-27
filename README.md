# 双极管理器（DExplorer）

原生 Kotlin Android 双窗口资源管理器。无登录、无广告、无 VIP、无网络权限，所有文件和密钥操作均在本机完成。

## 功能

- 双窗口滑动切换、独立目录、跨窗口复制/移动、多选、分享、重命名、搜索、排序、收藏。
- ZIP 安全解压、条目预览/提取、文本编辑、图片缩放、SHA-256 校验、回收站、存储分析。
- APK 信息读取、ZIP 级解包与重打包、已安装应用 base/split APK 提取、系统安装器。
- AndroidKeyStore 本地 RSA 密钥生成与管理、PEM 证书导出、APK v1/v2/v3 签名及校验。

APK 解包是资源/ZIP 级操作，不等同于完整 Apktool 或 Smali 反编译。修改后的 APK 需重打包并重新签名；覆盖安装要求签名身份一致。

## 构建

需要 JDK 17、Android SDK 35。

```bash
./gradlew testDebugUnitTest assembleRelease
```

最低 Android 8.0（API 26）。共享存储管理需要用户主动授予“所有文件访问”权限，Android 系统保护目录仍可能受到平台限制。
