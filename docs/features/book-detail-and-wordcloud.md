# 书籍详情页、封面管理、关键词词云与文件替换

本文档说明从书库点击某本书进入「书籍详情页」后的全部功能实现、数据联动规则以及文件清理边界。

> 核心源码：[BookDetailScreen.kt](../../app/src/main/java/com/ebookreader/ui/detail/BookDetailScreen.kt)、[BookDetailViewModel.kt](../../app/src/main/java/com/ebookreader/ui/detail/BookDetailViewModel.kt)、[WordCloud.kt](../../app/src/main/java/com/ebookreader/ui/detail/WordCloud.kt)、[AddRelatedBookDialog.kt](../../app/src/main/java/com/ebookreader/ui/detail/AddRelatedBookDialog.kt)。

---

## 一、封面展示、保存与更换

- **封面放大预览**：点击详情页封面（`120.dp` 宽、宽高比 `0.7`）弹出 `Dialog` 大图预览（无封面时显示占位图标，当前不支持双指缩放），底部提供「保存到相册」与「更换封面」两个按钮。
- **保存到相册（`saveCoverToGallery()`）**：
  - 通过 `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` 写入相册（`Pictures/`，文件名 `cover_${book.title}.jpg`）；
  - *已知兼容性注意点*：当前实现直接写入 `RELATIVE_PATH`，未为 Android 8–9（API 26–28）提供降级分支，在 Android 10+ 正常工作，Android 8–9 会捕获异常提示「保存失败」。
- **从相册更换封面（`updateCover()`）**：
  - 调用系统图片选择器（`image/*`），解码后若宽或高大于 `400px`，则按 `minOf(400f / w, 400f / h)` 等比缩放到最长边 `400px`（不裁切、≤400px 不放大），以 JPEG 85% 质量保存至 `filesDir/covers/book_${book.id}_${timestamp}.jpg` 并更新数据库；
  - *注意点*：更换封面时不会自动删除旧封面文件。

---

## 二、元数据编辑、AI 简介与标签快编

- **编辑书籍信息**：顶栏编辑按钮弹窗修改书名、作者、简介；点击「保存」时，如果作者字段有变化，会自动调用 `syncAutoRelationsForBook()` 重建同作者自动关联。
- **AI 生成简介**：开启 AI 插件时编辑弹窗出现该按钮，取全书前 `1,000` 字调用主模型生成 ≤100 字中文简介并**仅回填到输入框**（需点「保存」才落库）。
- **标签与关键词双视图切换**：
  - 详情页中「标签」与「关键词」共享区块，点右上角切换图标互换；
  - 标签态用 `FlowRow` 展示全库标签（本书已绑定的排在最前），点击即实时增删绑定；「已阅」「置顶」使用专属高亮色；点 `+` 可原地新建并直接绑定标签。

---

## 三、关键词词云算法与交互（`WordCloud.kt`）

- **排序与字号曲线**：按权重降序排列，采用二次曲线放大高权重差异：
  $$\text{fontSize}(w) = 12 + 28 \cdot w^2 \quad (\text{sp},\ w \in [0, 1]，范围\ 12\text{sp}\sim40\text{sp})$$
  权重 `> 0.7` 加粗（`SemiBold`），统一单色 `onSurface` 85% 透明度。
- **阿基米德螺线防重叠布局（`spiralPlacement`）**：
  - 权重最高的第 1 个词居中放置；
  - 其余词沿阿基米德螺线 $r = 2.0\theta$（步长 `0.10 rad`）向外搜索首个满足「中心在内切椭圆内 + 不超画布边界 + 含 `5.dp` 间距不与已有词框碰撞」的位置，实在放不下的低权词自动跳过。
- **点击查权重**：点击词云中任意词，在其正上方弹出浮动气泡 `"{关键词} · 权重 0.XX"`，点击屏幕任意处关闭。
- **手动生成 / 重新生成**：调用 `keywordExtractor.extract(book.id, forceReindex = true)` 先清空该书旧分块（级联清向量）、从文件重抽文本分块，再执行纯本地离线提取（详见 [embedding-and-rag.md](./embedding-and-rag.md)）覆盖写库。

---

## 四、相关书籍与单书推荐切换

- **视图切换**：开启「智能推荐」插件时，区块标题栏可点击切换图标在「相关书籍」与「推荐书籍」之间切换；关闭插件时仅显示「相关书籍」。
- **相关书籍态**：
  - 横向卡片展示全部非 `BLOCKED` 关联书，点击跳转对方详情页；点右上角 `×` 立即移除（无确认框：`AUTO` 关联转为 `BLOCKED` 防自动重建，`MANUAL` 关联直接删记录）；
  - 点 `+` 打开 [AddRelatedBookDialog.kt](../../app/src/main/java/com/ebookreader/ui/detail/AddRelatedBookDialog.kt)，支持按书名/作者过滤，**先勾选多本 → 点「添加 (N)」确认**后才批量写入 `MANUAL` 关联。
- **单书推荐态**：首次切入时惰性运行五路加权推荐（详见 [recommend-stats-and-data.md](./recommend-stats-and-data.md)），点击本机书籍跳转其详情页，点击联网书用系统浏览器打开链接。

---

## 五、更新书籍文件（换源不丢笔记与时长）

点击顶栏更多菜单「更新」选择新文件后，先调用 `BookImporter.importFromUri()` 解析新文件，然后精确区分替换与保留字段：

- **替换的 9 个字段**：`filePath`、`format`、`fileSize`、`totalPages`、`currentPage`（钳制在新总页数范围内）、`currentLocator`（置 `null`）、`coverPath`（新书带封面才换，否则沿用旧封面）、`originalFilePath`、`totalCharacters`。
- **完整保留的数据**：`id`、书名、作者、简介、累计阅读时长、添加/最近阅读时间，以及全部标签、相关书籍、书签、划线批注、AI 对话、拆书结果。
- **收尾动作**：删除旧主书籍文件与被替换的旧封面（不会清理旧 `.txt`/`.genv`/繁简副本），强制重算分块与关键词，并重建同作者自动关联。

---

## 六、删除书籍（数据库级联 vs 物理文件）

点击「删除」并二次确认后，执行 `DELETE FROM books WHERE id IN (...)`：
- **数据库自动级联清理（10 张表）**：`book_tag_cross_ref`、`book_relation_cross_ref`、`bookmarks`、`annotations`、`chapters`、`conversations`（及下属 `chat_messages`）、`book_chunks`（及下属 `chunk_embeddings`）、`book_keywords`；
- **保留历史不级联（2 张表）**：`book_decomposition`（拆书记录）、`daily_book_reading`（单日阅读记录，保证历史统计不丢）；
- **物理文件不立即删除**：`deleteBooks()` 仅移除书架数据库记录，不直接删除磁盘上的书籍文件或封面（如需释放历史残留书籍文件空间，可在「设置 → 数据管理 → 清理存储」统一清理孤儿文件）。
