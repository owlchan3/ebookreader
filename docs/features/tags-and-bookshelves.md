# 书籍标签、命名书架（标签组）与书库检索机制

本文档说明 EBookReader 中**标签（Tag）**、**命名书架 / 标签组（TagGroup）**、**书库文本搜索与排序**以及**相关书籍关联**如何协同工作。

---

## 一、核心概念与数据关系

系统里有三层核心数据表（位于 [AppDatabase.kt](../../app/src/main/java/com/ebookreader/data/local/AppDatabase.kt)）：

| 概念 | 实体 / 表名 | 作用 |
|---|---|---|
| **标签** | `TagEntity`（`tags`） | 书籍的分类属性，名称全局唯一（`UNIQUE`） |
| **书-标签关系** | `BookTagCrossRef`（`book_tag_cross_ref`） | 书与标签的多对多绑定，双外键 `ON DELETE CASCADE` |
| **命名书架（标签组）** | `TagGroupEntity`（`tag_groups`） | 保存的标签检索条件，可作为书库顶部的快捷标签页（`isTab = true`） |
| **相关书籍** | `BookRelationCrossRef`（`book_relation_cross_ref`） | 记录两本书的关联状态：`AUTO(0)` / `MANUAL(1)` / `BLOCKED(2)` |

### 两个内置特殊标签（系统自动维护、不可删除/改名）
在 `TagRepositoryImpl` 初始化时，系统会在后台幂等创建两个特殊标签（定义在 [Tag.kt](../../app/src/main/java/com/ebookreader/domain/model/Tag.kt)）：
1. **「已阅」**（`READ_TAG_NAME = "已阅"`）：
   - 在「阅读统计」中，贴了「已阅」的书直接按**全书总字数**计入已读字数（即使翻页进度停在末尾前几页）；
   - 在推荐页的随机补位推荐中会自动排除「已阅」书籍。
2. **「置顶」**（`PIN_TAG_NAME = "置顶"`）：
   - **仅在「最近阅读」排序模式下生效**，将贴了「置顶」标签的书整体提到书库最前（置顶组与非置顶组内部仍各自按最近阅读时间倒序）。

> 保护机制：`SettingsViewModel.deleteTag()` 与设置页 UI 会拦截对「已阅」「置顶」的编辑与删除操作。

---

## 二、标签与书架（标签组）如何相互作用

可以把「命名书架」理解成**“把一条标签筛选公式存成快捷按钮”**——书架本身不直接存放书籍副本，而是动态按标签条件实时筛选书库。

```mermaid
flowchart TD
    A["用户给书打标签<br/>(BookTagCrossRef)"] --> D["书库实时筛选"]
    B["用户在标签搜索框构造公式<br/>TokenEditor: (科幻 AND 经典) AND NO 言情"] --> C["保存为命名书架<br/>TagGroupEntity.query + tagIdsJson"]
    C --> E["点击顶部书架 Tab<br/>selectTagGroup()"]
    E --> F{"group.query 是否非空？"}
    F -- 是（新模式） --> G["queryToTokens() 还原完整表达式<br/>支持嵌套括号与 NO 取反"]
    F -- 否（旧数据兼容） --> H["解析 tagIdsJson 还原标签<br/>按 logicType (AND/OR) 拼回表达式"]
    G --> I["parseTagQueryFull()<br/>递归下降解析 → CNF 合取范式"]
    H --> I
    I --> D
```

### 1. 标签布尔搜索如何计算（`TokenEditor` → CNF）
- **输入编辑**：[TokenEditor.kt](../../app/src/main/java/com/ebookreader/ui/bookshelf/TokenEditor.kt) 维护一串 `TagToken`（`TAG`、`AND`、`OR`、`NO`、`LPAREN`、`RPAREN`）和光标位置；括号颜色深度由 `BookshelfViewModel.computeDepths()` 计算。每次增删都会通过 `tokensToQuery()` 按空格拼回字符串 `_searchQuery`。
- **语法与优先级**：[BookshelfViewModel.kt](../../app/src/main/java/com/ebookreader/ui/bookshelf/BookshelfViewModel.kt) 中的 `parseTagQueryFull(query, tags)` 是递归下降解析器：
  - 优先级：`括号 ()` > `NO` > `AND` > `OR`；
  - `OR` 会通过 `orCnf()` 对左右子句做分配律展开，转成标准 **CNF（合取范式）**：
    - 例如 `科幻 AND 历史 OR 悬疑` → `positiveGroups = [[科幻, 悬疑], [历史, 悬疑]]`（即“同时满足（科幻或悬疑）且（历史或悬疑）”）；
  - `NO 标签` 或 `NO (A OR B)` 会把被排除的标签 ID 收集进 `negativeTagIds`；
  - 标签名匹配**忽略大小写**。
- **执行筛选**：
  - 含 `NO` 排除条件 → `BookRepositoryImpl.getBooksByTagGroupsWithNegation()` 在内存合并书库与全部书-标签关系，排除含任一负标签的书，并要求满足全部正子句；
  - 无 `NO` 条件 → 按子句数量走 SQL（`BookDao.getBooksByAllTags` / `getBooksByAnyTags` / `getBooksByTagGroups`）。

### 2. 保存书架与切换书架
- 点击保存时，`BookshelfViewModel.saveCurrentFilterAsGroup(name)` 要求公式中至少包含一个标签，按 `NO > AND > OR` 记录一个摘要 `logicType`，并同时写入：
  - `query`：完整的布尔表达式原文（如 `科幻 AND NO 言情`）；
  - `tagIdsJson`：涉及到的标签 ID 数组（用于展示及兼容旧版逻辑）。
- 点击顶部书架 Tab 时，优先按 `query` 完整还原表达式；只有早期没有 `query` 字段的旧书架才回退到 `tagIdsJson + logicType`。

### 3. 联动影响速查表（修改/删除时会发生什么？）

| 操作 | 对书-标签绑定的影响 | 对命名书架（`TagGroup`）的影响 |
|---|---|---|
| **删除一个标签** | Room 外键 `CASCADE` 自动解除所有书的该标签 | 1. `tagIdsJson` 里残留的旧 ID 读取时自动忽略；<br>2. **注意**：`tag_groups.query` 里的标签名文字**不会自动改写**——解析时找不到该标签会映射为 `-1L`（正条件会导致该子句筛不出书；`NO` 条件会忽略该不存在标签）。 |
| **重命名一个标签** | 不影响（靠 `tagId` 绑定） | **已同步重写**：`TagRepositoryImpl.updateTag()` 改名时按 token 边界精确同步重写 `tag_groups.query` 中的旧标签名（不误伤运算符与其他标签子串），命名书架持续生效。 |
| **删除一个书架** | **完全不影响**标签本体及书的标签 | 仅删 `tag_groups` 记录；若删的是当前激活书架，自动切回「全部书籍」。 |
| **删除一本书** | Room 外键 `CASCADE` 自动清理该书的标签与关联记录 | 无影响。 |

---

## 三、书库卡片显示、文本搜索、排序与批量操作

### 1. 书库 3 列网格卡片与导入进度首格（[BookshelfScreen.kt](../../app/src/main/java/com/ebookreader/ui/bookshelf/BookshelfScreen.kt) & [BookCover.kt](../../app/src/main/java/com/ebookreader/ui/common/BookCover.kt)）
- **无框立体书封与素雅自动书封**：3 列呼吸感网格（左右边距与列间距 `16.dp`、行距 `20.dp`），去除外层白色卡片套框；封面区宽高比 `0.72`，叠加左侧精装书脊折痕微高光与自然投影。无封面（或封面加载失败）时根据书名 FNV-1a 哈希从 `DesignTokens.kt` 的 6 套莫兰迪/宣纸色板自动生成带细内框装帧线、衬线体书名与作者落款的素雅书封；下方左对齐单行书名与单行作者（空作者保留单行占位，保证整行等高以维持 `VerticalScrollbar` 比例精度）；
- **封面底边极细阅读进度条**：实时监听 `ai_plugin_prefs` 的 `bookshelf_show_progress`（默认开启）。开启且已开始阅读时，在封面底边内嵌一条 `2.5.dp` 极细品牌色进度条（未开卷新书保持封面干净，不占卡片额外文字行高）；
- **无框命名书架胶囊栏**：顶部快捷书架筛选栏采用无描边圆角胶囊，左右边距与下方网格严格对齐；
- **导入进度首格卡片**：正在导入时在网格第 1 格插入同比例「导入中…」卡片，批量导入显示确定进度条与 `已处理 / 总数`，单本导入显示旋转指示器。

### 2. 文本搜索、排序与多选批量操作
- **文本搜索（`SearchMode.TEXT`）**：将输入框按空白切分为多个关键词，执行**多词 AND 匹配**（每个词都必须命中，忽略大小写），匹配字段为：`书名 (title)`、`作者 (author)`、`格式 (format)`（例如输入 `刘慈欣 epub` 可精准筛出该作者的 EPUB 书）。
- **排序模式（`SortMode`）**：
  - `RECENT`（最近阅读，`lastReadTimestamp` 降序，**唯一叠加「置顶」标签的模式**）
  - `TITLE`（按书名）
  - `AUTHOR`（按作者）
  - `DATE_ADDED`（按添加时间）
- **多选批量操作**：长按书架卡片进入多选（顶栏切换为 `已选 N 本` 并隐藏书架 Tab），提供 4 项操作：
  1. **全选**：选中当前筛选结果中的全部书籍；
  2. **标签**：弹窗批量添加、移除或原地新建并绑定标签（操作后保持多选态）；
  3. **关联**：选中 ≥2 本时两两互建 `MANUAL` 手动关联并退出多选；
  4. **删除**：二次确认后仅从数据库移除（物理文件留待「清理存储」处理）。

---

## 四、相关书籍关联机制（`book_relation_cross_ref`）

为防止 A→B 与 B→A 重复存两条记录，写入时强制按 `first = minOf(a, b)`、`second = maxOf(a, b)` 规范化，查询时用双向 `UNION` 排除 `BLOCKED` 状态。

关联分为三种状态（`BookLinkStatus`）：
1. **自动关联（`AUTO = 0`）**：
   - 在导入新书、替换书籍文件、编辑作者后触发 `BookRepositoryImpl.syncAutoRelationsForBook()`；
   - 按 `,` / `，` / `&` / `/` / `;` 切分多作者，过滤 `"未知作者"` / `"佚名"` / `"Unknown"` / `"anonymous"` 及不足 2 字的片段；
   - 先清空该书旧的 `AUTO` 边，再用 `LIKE` 查找同作者书籍；**如果两本书之间已经存在 `MANUAL` 或 `BLOCKED` 记录，则跳过不覆盖**。
2. **手动关联（`MANUAL = 1`）**：
   - 通过详情页「添加相关书籍」或书架多选「建立关联」写入（`REPLACE` 覆盖已有状态，可解除先前的 `BLOCKED`）。
3. **屏蔽关联（`BLOCKED = 2`）**：
   - 当用户在详情页移除一条 `AUTO` 关联时，系统不是直接删记录，而是把状态改写为 `BLOCKED`，防止下次重新导入/编辑作者时又把这条不想看到的关联自动加回来；
   - 移除 `MANUAL` 关联则会直接删除记录。

---

## 五、源码索引与已知开发注意点

- 核心文件：
  - [BookshelfViewModel.kt](../../app/src/main/java/com/ebookreader/ui/bookshelf/BookshelfViewModel.kt)（搜索、排序、Token 编辑器、CNF 解析、书架保存）
  - [TagDao.kt](../../app/src/main/java/com/ebookreader/data/local/dao/TagDao.kt) / [BookDao.kt](../../app/src/main/java/com/ebookreader/data/local/dao/BookDao.kt)
  - [TagRepositoryImpl.kt](../../app/src/main/java/com/ebookreader/data/repository/TagRepositoryImpl.kt) / [BookRepositoryImpl.kt](../../app/src/main/java/com/ebookreader/data/repository/BookRepositoryImpl.kt)
  - [TagManagementScreen.kt](../../app/src/main/java/com/ebookreader/ui/tags/TagManagementScreen.kt)
- **已完成的健壮性加固**：
  1. `BookshelfViewModel.parseTagQueryFull` 已改为无共享可变状态的局部 `TagQueryParser` 实例，多线程并发安全；
  2. 标签重命名已自动同步重写 `tag_groups.query`。
