# 开发环境与本地配置说明

## 1. 基础环境要求

- **工作区根目录**：推荐直接打开 `D:\EBookReader\ebook-reader`（真正的 Git 仓库与 Gradle 根目录）；同时外层 `D:\EBookReader` 也已配置 `AGENTS.md` 与 `.agents/skills.json` 自动转发指针，无论打开哪一层，新对话都能自动加载全部规则与项目技能。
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

本项目的 `debug` 与 `release` 共用 `applicationId = com.ebookreader`。由于手机端日常运行的是正式签名版，**默认应构建并安装 `app-release.apk`**，这样可直接覆盖安装并完整保留手机内已有书库、阅读进度、划线批注及本地 49MB 离线词典。

若手机通过 USB 调试连接，可使用本机 `adb` 快速覆盖安装与抓取崩溃日志：
```powershell
adb devices
# 默认推荐：覆盖安装正式签名包（不丢手机书库数据）
adb install -r app\build\outputs\apk\release\app-release.apk
# 仅在排查偶发底层崩溃、需要 BuildConfig.DEBUG 日志时使用 Debug 包
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb logcat -c
adb logcat *:E AndroidRuntime:E
```

## 5. 日常 AI 协作、防脏对话与版本回退 SOP

### 5.1 「一件事开一条新对话」标准节奏
- **为什么不留一条超长“总管对话”**：长对话会被反复有损压缩、混入推翻的废案与旧报错（形成“脏对话”），且每轮重发历史上下文会成倍消耗额度。项目真正的“全局总管”是仓库内的 `AGENTS.md` + `docs/roadmap.md` + `docs/plans/*` + `docs/lessons-learned.md`。
- **开新对话起手口令**（无需长篇复述项目背景）：
  > “我想做 XXX（或修 XXX 问题），请先按 `AGENTS.md` 查阅对应功能文档、规划文档和踩坑库再动手。”
- **大功能规划与执行分离**：遇到跨模块大改版，单独开一条讨论对话（可配合 `/plan` 或 `/grill-me`）只定方案不改代码，落盘到 `docs/plans/*.md` 后关闭；随后每落地一小步各开一条干净的执行对话。
- **结单落盘口令**（关闭对话前保存有价值上下文）：
  > “这轮验收通过，请把本次改动要点与新踩坑经验同步到 `docs/` 并提交干净。”
- **中途瘦身**：同一件事做到一半若对话变长，可使用 `/compact` 压缩历史；新产生个人协作偏好可使用 `/learn` 或让 AI 写入 `AGENTS.md`。

### 5.2 版本存档点与随时回退
- 所有新功能与修复均在独立分支（`feat/*`、`fix/*`）以**小步原子提交**推进，单次提交只做一件事。
- **单功能回退（“抽积木”）**：只需告诉 AI “撤销某个功能/某次提交，保留其余改动”，由 AI 执行 `git revert <commit>`。
- **整阶段回退与里程碑发版**：手机实测 `app-release.apk` 满意后，再通知 AI 合入 `main` 并打语义化版本标签（如 `v1.1.1`），随时可按分支或标签一键回到任意稳定版本。
