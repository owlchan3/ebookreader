# 阅读器开关书动效 & 书内拟真翻页 — 交接文档（2026-12-28）

> **用途**：供新开对话直接接手「书籍翻开/合上动效」与「书内可选拟真翻页」的精细调优，无需重扫上下文或返工推荐系统。

---

## 一、已完成并合并推送至 `main` 的基线（`v1.2.1`）

以下内容已全部验证通过并推送至 GitHub `origin/main`（最新提交 `57d6e81`）：
1. **推荐算法系统重构（Stage R0–R3）与真机反馈收口**：
   - `KeywordScoring`（亚线性 TF + 分块分布度 + 比例缩放 MMR + `[0.15, 1.0]` 权重平滑）与 `KeywordUpgradeManager`（启动延迟 2.5s 后台静默自动重算旧词云，逐本断点续传）；
   - `UserPreferenceProfileBuilder`（外部「已阅」按字数 450 字/分估算等效时长 + Hill 慢-快-慢衰减 + 系统标签剥离 + 负反馈 30 天衰减）；
   - `RecommendationScorer` 钟形 `collectionWeight(df, totalBooks)` + 本地四路融合（保留老书重温）+ `BookDetailViewModel` 联动；
   - `OnlineSourceHub` 三层多源矩阵（新增微信读书/Bangumi/Apple Books/Gutendex/纵横/刺猬猫/红袖/塔读，修复豆瓣误杀与串行截断）+ `CancellableHttp`（可取消异步 2.4s 硬超时）+ 全源 `SourceCircuitBreaker`；
   - `RecommendationRanker` 跨源合并/校准/MMR + 本地与联网统一曝光降权逐渐恢复 + 单批 ~24–28 本两段渐进加载；
   - `BookVectorStore`（方案 4A 轻量二进制缓存 `filesDir/recommend/book_vectors.bin`，零 Room 迁移，只读主路径 `< 5ms` 零阻塞）+ `SemanticInterestClusterer` 多兴趣簇；
   - 去掉词云生成时闪烁圆角骨架屏；版本号升级至 `1.2.1`（`versionCode = 72`）。
2. **新增工程经验**：已同步沉淀至 [docs/lessons-learned.md](../lessons-learned.md)（#24–#27）。

---

## 二、当前分支 `feat/page-curl-tuning` 上的未合并改动（已编过、单测全绿，待调优手感）

为保持 `main` 稳定，本轮「贝塞尔对角折角翻页 + 书内可选拟真翻页」已独立保存在分支 **`feat/page-curl-tuning`**（基于 `main@57d6e81`），包含：

| 文件 | 当前实现内容 |
|---|---|
| `readium-kit/.../WebViewScrollController.kt` & `ReflowableWebRenditionState.kt` | 模块 E 增量扩展：`moveLeft/Right/Top/Bottom/Forward/Backward(animated = false)` 与 `controller.jumpForward() / jumpBackward()`（0ms 无动画瞬跳，已登记 [docs/readium-patches.md](../readium-patches.md)） |
| `app/src/main/java/com/ebookreader/ui/reader/BezierPageCurlGeometry.kt` | 纯 Kotlin 对角折角垂直平分折线求解器（支持右下/右上双锚点、三角折角 → 整页梯形翻过、精确镜像点计算），配套单测 `BezierPageCurlGeometryTest.kt` |
| `app/src/main/java/com/ebookreader/ui/reader/BookOpenCloseOverlay.kt` | 共享 `drawBezierPageCurl()` 与开关书覆层（100% 不透明前页 + 纸背，无半透明透字） |
| `app/src/main/java/com/ebookreader/ui/reader/PageCurlOverlay.kt` | 书内可选「拟真翻页」覆层：`PixelCopy` 截帧、底层 `jumpForward/Backward` 瞬跳、左右缘点按与手指实时拖拽掀角、12% 纸背镜像微透墨迹、1 页回翻缓存、长按选词透传 |
| `ReaderViewModel.kt` / `ReaderSheets.kt` / `ReaderScreen.kt` | 「阅读排版 → 翻页方式」升级为三选一：`左右翻页 (slide)` / `拟真翻页 (curl)` / `上下滚动 (scroll)`，持久化键 `reader_page_turn_mode` |

---

## 三、前 3 轮开关书与翻页动效的真机踩坑记录（避免新对话走弯路）

1. **第 1 轮（3D 硬板绕左书脊翻转）**：精装布面 + 厚重书脊条 + 标题铭牌框 + 刚性平面 `rotationY`，用户反馈**「太硬了」**（像开关木板门）。
2. **第 2 轮（垂直圆柱纸卷横扫）**：改为柔性纸页但沿垂直中轴平移 + `0.91` alpha，用户反馈**「关闭时半透明透字」**且**「像卷轴而不是翻开」**。
3. **第 3 轮（当前 `feat/page-curl-tuning`：纯多边形对角折角反射）**：虽已实现 100% 不透明对角折角与书内三选一「拟真翻页」，但用户实测仍不够满意——可能痛点需在新对话开场先让用户 pinpoint（常见原因包括）：
   - **视觉质感**：折角仍是偏平的二次贝塞尔多边形，缺少真正像微信读书 / 掌阅 / Apple Books 那种**曲面卷曲网格（`drawBitmapMesh` 真实贝塞尔圆柱曲面变形 + 细腻边缘光影）**，或者文字镜像/折影生硬；
   - **跟手与时机**：`PixelCopy` 截帧与 `jumpForward()` 跨章/单页时序微顿、反向翻页首次未命中缓存时闪烁 1 帧、或拖拽触点与书脊约束在边缘处跳变；
   - **开关书体验**：用户期望的「翻开/合上」可能是**从书架封面位置原地展开放大并翻开书封**（共享元素/坐标展开 + 翻页），而不是全屏切入后再翻一张纯色白纸。

---

## 四、新对话开场建议工作流

1. **先问清 2–3 个具体不满点**（不要盲改！）：
   - 分别针对「**开关书动效**」和「**书内拟真翻页**」，具体哪里出戏？（形状/弯曲度、阴影质感、速度节奏、截帧卡顿/闪烁、还是期望从书架封面原地翻开？）
   - 是否有参考 App（如微信读书 / 掌阅 / Apple Books / 静读天下）的风格偏好？
2. **明确架构与落点**：
   - 若要真·曲面卷纸质感：可将 `drawBezierPageCurl` 升级为经典 **三段式贝塞尔曲线 + 曲面卷边（`Canvas.drawBitmapMesh` 或精确经典 Android 贝塞尔卷角公式 `a/b/c/d/e/f/g/h/i/j/k`）**，并用 `Canvas` 离屏层做自然曲面渐变；
   - 若要书架封面原地翻开：记录被点击书籍卡片在窗口中的 `Rect`，传入 `Reader` 路由或共享状态，从封面卡片位置原地展开并翻开真实封面图；
   - 改动继续留在 `feat/page-curl-tuning` 分支迭代，真机满意后再合并入 `main`。
