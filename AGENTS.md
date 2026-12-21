# EBookReader — AI 协作开发规则（AGENTS.md）

本项目是 Android 本地电子书阅读器 `EBookReader`（包名 `com.ebookreader`），请在仓库根目录运行构建与 Git 命令。
所有后续开发、排错与重构遵循**低风险、小步提交、可独立回退、自动化验证优先**原则。

## 1. 关键上下文与按需文档

每次任务不要全盘扫描整个仓库（尤其不要搜索 `readium-kit/demos/`、`readium-kit/test-app/`、`readium-kit/docs/`）。先按需查阅：

- 架构、模块边界与巨石文件拆分规则：`docs/architecture.md`
- **各功能模块详解与提示词/算法文档总索引**：`docs/features/README.md`
- **踩坑与回归经验库（做新功能/写单测前必查）**：`docs/lessons-learned.md`
- **专项演进规划（做 AI 升级或 UI 改版前必查）**：`docs/plans/ai-evolution-plan.md`、`docs/plans/ui-redesign-plan.md`
- 魔改 Readium 补丁台账与不变量：`docs/readium-patches.md`
- Room v22 数据库与备份兼容指南：`docs/database-guide.md`
- 环境搭建、JDK/词典/签名配置：`docs/dev-setup.md`
- 待办路线图与版本历史：`docs/roadmap.md`、`CHANGELOG.md`
- 项目专属操作剧本（Skills）：`.agents/skills/<skill-name>/SKILL.md`

## 2. 技术栈与构建速查

- **核心版本**：Kotlin `2.3.20` · AGP `9.0.0`（`android.builtInKotlin=true`、`android.newDsl=true`，**无需** `kotlin-android` 插件）· Gradle `9.1.0` · KSP `2.3.4` · Jetpack Compose（M3 `1.4.0`）· Room `2.8.4` · Readium `3.3.0`（Composite Build `includeBuild("readium-kit")`）。
- **构建与验证命令**（在仓库根目录执行；Windows 如遇 `JAVA_HOME` 无效，先设 `$env:JAVA_HOME = 'C:\Program Files\Java\jdk-17'`）：
  - 单元测试：`.\gradlew.bat :app:testDebugUnitTest --console=plain`
  - Debug 编译校验：`.\gradlew.bat :app:compileDebugKotlin --console=plain`
  - 正式签名包（本机真机覆盖安装默认交付物）：`.\gradlew.bat :app:assembleRelease --console=plain`
  - Debug 打包（CI 及无签名环境使用）：`.\gradlew.bat :app:assembleDebug --console=plain`
  - 静态检查：`.\gradlew.bat :app:lintDebug --console=plain`

## 3. 代码地图

| 目录 / 文件 | 职责 |
|---|---|
| `app/src/main/java/com/ebookreader/di/Injector.kt` | 手动单例依赖注入入口（无 Hilt/Koin） |
| `app/src/main/java/com/ebookreader/data/importer/` | 书籍导入门面 `BookImporter` 与自研 `mobi/*` 解析器 |
| `app/src/main/java/com/ebookreader/data/local/` & `data/dictionary/` | Room `AppDatabase`（v22 / 16 表）、DAO、Entity、词典解析器与 `DictionaryService` |
| `app/src/main/java/com/ebookreader/data/backup/` | 全库 ZIP 备份与破坏式恢复 `BackupManager` |
| `app/src/main/java/com/ebookreader/data/ml/` | 端侧 ONNX 向量模型 `EmbeddingModel`、关键词提取 `KeywordExtractor` |
| `app/src/main/java/com/ebookreader/data/network/` | `ApiKeyManager`、DeepSeek/OpenAI 兼容客户端、云端 TTS、推荐书源 |
| `app/src/main/java/com/ebookreader/ui/reader/` | 阅读器核心（流式/固定/PDF、TTS、批注、词典、选词浮层） |
| `app/src/main/java/com/ebookreader/ui/chat/` & `ui/decompose/` | 全书 RAG 问答、AI 后台拆书服务与引擎 |
| `app/src/main/java/com/ebookreader/ui/bookshelf/` & `ui/recommend/` | 书库、标签布尔检索、本地与联网推荐评分器 |
| `readium-kit/` | 内置 Readium 源码（含 9 个定制补丁文件，修改前必读 `docs/readium-patches.md`） |

## 4. 不可破坏的工程红线（Never Break）

1. **安全与隐私**：严禁提交 `keystore.properties`、`keystore/`、`*.jks`、`*.keystore`、`local.properties`、任何真实 API Key，以及 `.gitignore` 排除的 49MB 离线词典（`app/src/main/assets/dictionaries/`）。
2. **分支与回退**：严禁在无确认情况下 `git reset --hard`、`git push --force` 或丢弃用户未提交改动。新功能或中型重构必须在独立分支（`feat/*`、`fix/*`、`refactor/*`）进行，单次提交只做一件事。
3. **Room 数据库安全**：
   - 修改任意 `@Entity` 表结构必须递增 `AppDatabase` 版本号并编写对应 `Migration`，禁止依赖 `fallbackToDestructiveMigration` 覆盖 v5+ 用户数据。
   - 保持 `exportSchema = true` 并将生成的 `app/schemas/` JSON 一并纳入版本控制。
   - 任何新表、新文件目录或新 `SharedPreferences` 文件必须核对 `BackupManager` 导出/恢复逻辑。
4. **导入器防崩溃守卫**：修改 `BookImporter` 或 `data/importer/mobi/*` 时，必须保留 `CancellationException` 透传 + `Throwable` 兜底（防止畸形文件触发 `OutOfMemoryError` / `StackOverflowError` 闪退）+ `finally` 删除临时文件，且不得绕过长度/深度上限常量。
5. **Readium 补丁保护**：修改 `readium-kit/` 前必须阅读 `docs/readium-patches.md` 与激活 `readium-patch` 技能，不得破坏选词坐标系契约、翻页防黑屏兜底、主题背景透明与横排强制规则；改完同步登记补丁台账。
6. **遏制巨石文件膨胀**：`ReaderViewModel.kt`（3200+ 行）、`SettingsScreen.kt`、`ReaderScreen.kt`、`BookImporter.kt`、`ChatRepositoryImpl.kt` 已过大。新增独立能力时**优先拆出高内聚协作者类/子 Composable**，不要继续往巨石文件堆叠逻辑；重构与新功能分拆提交。
7. **禁止隐藏控制字符**：源码中表示空字符或控制字符必须使用 Unicode 转义（如 `'\u0000'`），严禁写入原始 `0x00` 字节。
8. **跨环境构建兼容**：禁止向 `gradle.properties` 新增或修改本机绝对路径；CI 通过 `-Dorg.gradle.java.home` 覆盖 JDK 路径。
9. **跨功能交互与边界意图验证**：凡改动共享持久化资源（`.epub` / Room / Prefs），必须排查所有读写同一资源的其他功能并补写**多步串联单测**（如「拆章后再合并另一章」）；在写边界报错前先核验是否应转化为合理的相邻用户意图（详见 `docs/lessons-learned.md`）。

## 5. 完成前必检门禁与高效协作约定

每次修改代码后、向用户汇报“完成”前，必须至少完成：
1. 运行受影响模块的 JVM 单元测试（`.\gradlew.bat :app:testDebugUnitTest --console=plain`）并全部通过；
2. 涉及功能/Bug 修改且本机存在 `keystore.properties` 时，默认构建正式签名包 `:app:assembleRelease`（产出 `app/build/outputs/apk/release/app-release.apk`），方便用户直接覆盖安装到手机、不丢失已有书库与笔记；
3. 检查 `git status` 与 `git diff --stat`，确认无误改、无敏感文件、无无关格式化噪声；
4. 按 Conventional Commits（如 `fix(mobi): ...`、`feat(reader): ...`、`refactor(reader): ...`、`docs(ai): ...`）清晰说明改动与回退方式。

### 成本与速度优化约定
- **按需查文档**：先读 `docs/features/README.md` 定位目标文件，避免全仓扫描；
- **子 Agent 轻重分层**：≤3 个文件的小改动由主 Agent 直接完成不派子 Agent；代码检索/盘点类只读子 Agent 默认优先选用轻量模型（如 `flash`）；仅在涉及核心底层（`readium-kit`、`EpubChapterSplitter`、`AppDatabase`、大重构）时启独立强模型交叉审查；日常任务不启用 Swarm。
