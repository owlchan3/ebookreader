# 开发环境与本地配置说明

## 1. 基础环境要求

- **工作区根目录**：请直接打开 `D:\EBookReader\ebook-reader`（不要打开上层 `D:\EBookReader`，上层目录不含 `.git` 且包含早期遗留目录）。
- **JDK**：JDK 17（AGP 9.0 + Gradle 9.1 要求）。
  - 本机实测 JDK 位于 `C:\Program Files\Java\jdk-17`。
  - 如果 Windows 环境变量 `JAVA_HOME` 指向无效路径（例如旧目录 `D:\Java`），在 PowerShell 执行 Gradle 前请先运行：
    ```powershell
    $env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'
    ```
  - Linux / GitHub Actions CI 中通过 `-Dorg.gradle.java.home="$JAVA_HOME"` 覆盖 `gradle.properties` 中的 Windows 路径，避免修改本地开发环境。
- **Android SDK**：在未入库的 `local.properties` 中配置 `sdk.dir=...`（Android Studio 打开项目会自动生成）。

## 2. 常用命令

```powershell
# 运行纯 JVM 单元测试（秒级，日常开发必跑）
.\gradlew.bat :app:testDebugUnitTest --console=plain

# 仅编译 Debug Kotlin（含 KSP 生成 Room Schema）
.\gradlew.bat :app:compileDebugKotlin --console=plain

# 构建 Debug APK
.\gradlew.bat :app:assembleDebug --console=plain

# 运行 Android Lint 静态检查
.\gradlew.bat :app:lintDebug --console=plain

# 构建 Release 签名包（需配置 keystore.properties，见下文）
.\gradlew.bat :app:assembleRelease --console=plain
```

## 3. 大体积资产与本地未入库文件

### 3.1 离线词典数据（约 49MB，`.gitignore` 已排除）
离线词典不提交到 Git 仓库，路径位于 `app/src/main/assets/dictionaries/`：
- `ecdict.jsonl`（约 5.8 MB，ECDICT 英汉词典）
- `moedict.jsonl`（约 44.7 MB，《重编国语辞典修订本》）

> 缺失这两个文件时，Debug 构建、单元测试与阅读主流程仍可正常运行（仅词典查询无词条返回）；打正式 Release APK 前请确认两文件已就位。

### 3.2 端侧向量模型（`bge-small-zh.onnx`）
当前模型与词表已随仓库存放于 `app/src/main/assets/ml/`。如需重新下载或校验，运行：
```powershell
powershell -ExecutionPolicy Bypass -File tools\download_embedding_model.ps1
```

### 3.3 Release 签名配置（严禁入库）
本地发版需在仓库根目录创建 `keystore.properties`（已在 `.gitignore` 中忽略）：
```properties
storeFile=keystore/release.jks
storePassword=<your-store-password>
keyAlias=<your-key-alias>
keyPassword=<your-key-password>
```

## 4. 真机安装与日志排查

若手机通过 USB 调试连接，可使用本机 `adb` 快速安装与抓取崩溃日志：
```powershell
adb devices
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb logcat -c
adb logcat *:E AndroidRuntime:E
```
