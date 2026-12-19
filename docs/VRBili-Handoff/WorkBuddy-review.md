# PiliBabel 互动功能独立核查与回归测试文档（WorkBuddy review）

- 核查人：WorkBuddy（独立静态核查，A2A 任务 20261217-220051-20b845bd10c7）
- 核查时间：2026-12-18（GMT+8）
- 基线：C:/Users/HP/Documents/ChatGPT/VR_Bilibili，PiliPlus / PiliBabel 完整导入源码（Flutter / Dart）
- 核查方式：**只读静态源码审查**。未编译、未登录、未发起任何写请求、未接触密钥与账号、未修改业务源码、未提交或推送。
- 只读范围：`client/lib/pages/video/introduction/ugc/view.dart`、`.../ugc/controller.dart`、`client/lib/pages/common/common_intro_controller.dart`、`client/lib/pages/video/pay_coins/`、`client/lib/pages/fav_panel/`、`client/lib/http/`。为定位界面入口与 VR 防误触参数，另以只读方式检索了 `README.md`、`client/lib/pages/video/view.dart`、`client/lib/pages/video/reply/`、`client/lib/pages/video/introduction/ugc/widgets/`。

## 0. 重要限制声明（务必先读）

1. 本文档是**静态核查**结论。所有"状态更新""回滚"描述均来自代码逻辑推演，**未在真机或模拟器上运行验证**。任务约束明确禁止编译、登录与写请求，因此无法做运行时确认。
2. "账号要求"中的登录判断来自源码里的 `isLogin` / `Accounts.main.isLogin` / `Accounts.main.csrf` 等读取，属静态事实；实际接口返回、风控、硬币余额、大会员/版权限制等**依赖服务端与登录态，未能验证**。
3. 本次审查早于当前 Cardboard 宿主实现。VR 注视和手柄桥接现已写入 Flutter 与 Android 源码，触摸采用 Android 向 Flutter 派发普通 `MotionEvent` 的路径。它们仍未编译或在设备运行验证。下文关于桥接未实现和旧驻留时长的说法保留为审查记录，当前状态以 [VR 适配设计](03-VR适配设计.md) 为准。
4. "与原版 B 站差异"中的"原版"指官方哔哩哔哩客户端的通行交互。差异结论来自源码注释与实现对比，**未做与官方 App 的逐版本实测对照**，仅供回归参考。

---

## 1. 总览：互动入口一览

视频简介面板的互动条由 `UgcIntroPanel.actionGrid()` 生成（`ugc/view.dart` 第 482-579 行），仅在竖屏或横屏（桌面除外）的 UP 主信息行内渲染。横竖屏均调用同一 `actionGrid`，按钮顺序固定：

| 顺序 | 按钮 | semanticsLabel | 点击回调 | 长按回调 |
|---|---|---|---|---|
| 1 | 点赞（thumbsUp） | 点赞 | 见"点赞"节的短按/长按分流 | 同左（长按触发三连） |
| 2 | 点踩（thumbsDown） | 点踩 | `handleAction(actionDislikeVideo)` | 无 |
| 3 | 投币（b） | 投币 | `actionCoinVideo` | 无 |
| 4 | 收藏（star） | 收藏 | `showFavBottomSheet(context)` | `showFavBottomSheet(context, isLongPress: true)` |
| 5 | 缓存（download，受 `Pref.showCacheBtn` 控制） | 缓存 | `videoDetailCtr.onDownload(context)` | 无 |
| 6 | 稍后再看（clock） | 再看 | `handleAction(viewLater)` | 无 |
| 7 | 分享（shareFromSquare） | 分享 | `actionShareVideo(context)` | 无 |
| 8 | AI 分析（auto_awesome，受 `Pref.enableAiChat` 控制） | AI分析 | `showAiChatBottomSheet` | 无 |

> 注意：**评论按钮不在这条 actionGrid 里**。评论入口在播放页的 Tab/面板（见第 7 节）。

---

## 2. 点赞（Like）

### 界面入口
- 组件：`ActionItem`，`icon=thumbsUp` / `selectIcon=solidThumbsUp`，`semanticsLabel='点赞'`，`text=stat.like` 格式化数（`ugc/view.dart` 第 493-504 行）。
- 该按钮**没有**直接传 `onTap`，而是传 `onStartTriple` / `onCancelTriple`。真正的"短按点赞、长按三连"分流发生在 `ActionItem` 与 `TripleMixin`（见第 5 节三连）。

### 源码函数与路径
- 状态位：`TripleMixin.hasLike`、`hasDislike`（`ugc/widgets/triple_mixin.dart` 第 14、92 行）。
- 短按点赞：`UgcIntroController.actionLikeVideo()`（`ugc/controller.dart` 第 301-321 行）。
- 点踩：`UgcIntroController.actionDislikeVideo()`（`ugc/controller.dart` 第 323-347 行）。
- 点踩开关事件：`onTap: () => handleAction(actionDislikeVideo)`（`ugc/view.dart` 第 509-511 行）。
- HTTP：`VideoHttp.likeVideo()`（`http/video.dart` 第 676-707 行），有 accessKey 走 APP 端 `Api.likeVideo`（`/x/v2/view/like`），否则回退 Web 端 `Api.likeVideoWeb`（`/x/web-interface/archive/like`）；`VideoHttp.dislikeVideo()`（第 710-730 行）仅 APP 端。
- 接口常量：`http/api.dart` 第 58、62、78-79 行。

### 账号要求
- `actionLikeVideo` / `actionDislikeVideo` 开头均判断 `!isLogin`，未登录 toast `账号未登录` 并 return（`controller.dart` 第 302、324 行）。
- 点踩额外要求 `Accounts.main.accessKey` 非空；为空由 `VideoHttp.dislikeVideo` 返回 `请退出账号后重新登录`（`http/video.dart` 第 714-716 行）。
- 点赞/点踩均依赖 `Accounts.main`（主账号）的 csrf / accessKey，**不是** heartbeat 或 recommend 账号。

### 失败回滚
- 点赞：`newVal = !hasLike.value`；仅当 `Success` 时 `stat.like += newVal ? 1 : -1`、`hasLike.value = newVal`，点赞同时置 `hasDislike=false`；失败走 `result.toast()`，**本地状态不变**。
- 点踩：仅 `res.isSuccess` 时翻转 `hasDislike`，并在点赞"踩"时把 `stat.like--`、`hasLike=false`；失败仅 toast。
- 触发防抖：点踩由 `handleAction` 包裹，`isProcessing` 为真时忽略重复点击（`common_intro_controller.dart` 第 38-45 行）。**点赞本身未走 handleAction**，长按/短按分流由 `TripleMixin` 的计时器控制（见第 5 节）。

### VR 防误触
- 短按判定依赖 `ActionItem` 的按下计时：移动端 200ms、非移动端 255ms（`triple_mixin.dart` 第 90-92 行）。VR 注视停留达阈值才会进入点击流程，天然过滤扫视误触。
- 依赖产品层约定：普通注视 1.1 秒触发；注视冷却 1.8 秒，触发后须移开视线再进入目标（`README.md` 第 43 行）。**该注视/冷却逻辑未在本次只读的 Flutter 源码内实现，属 Cardboard/手柄桥接层，待真机验证。**
- 手柄 A / 方向键确认为当前注视目标（`README.md` 第 33 行）。

### 人工验收场景
1. 未登录点赞 → 应 toast `账号未登录`，点赞数不变。
2. 登录态点赞 → 图标变实心、计数 +1；再点一次 → 取消赞、计数 -1。
3. 点赞后再点踩 → 赞取消且计数 -1、踩选中；再点踩 → 取消踩。
4. 断网/接口报错 → toast 错误信息，计数与图标保持交互前状态（无本地"假成功"）。
5. VR：注视点赞按钮不足停留时长 → 不触发；冷却期内重复注视同一位置 → 不重复触发。
6. 快速连点 → `handleAction` 应只放行一次（点踩路径）。

---

## 3. 投币（Coin）

### 界面入口
- 组件：`ActionItem`，`icon=b`，`semanticsLabel='投币'`，`text=stat.coin` 格式化数（`ugc/view.dart` 第 517-527 行）。
- 点击 → `TripleMixin.actionCoinVideo()`（`triple_mixin.dart` 第 38-62 行）→ 弹出 `PayCoinsPage`（`pay_coins/view.dart`）。
- 投币弹层为全屏风格浮层：`PayCoinsPage.toPayCoinsPage()` 用 `PublishRoute` + 225ms 淡入（`pay_coins/view.dart` 第 41-66 行）。

### 源码函数与路径
- 前置校验：`actionCoinVideo`（`triple_mixin.dart` 第 38-62 行）：未登录拦截、达上限拦截、余额不足仅 toast 不拦截。
  - 上限规则 `reachCoinLimit`（第 30-32 行）：无版权视频 `coinNum>=1` 即到顶；有版权 `coinNum>=2` 到顶。
  - `isHasCopyright(copyright) => copyright != 2`（第 26-28 行），即 `copyright==2` 视为无版权/转载，只能投 1 枚。
- 投币面板：`_PayCoinsPageState`（`pay_coins/view.dart`）：
  - 可选 1/2 枚由 `_canPay(index)` 决定（第 103-111 行），依赖 `GlobalData().coins` 余额与 `hasCoin`。
  - 有版权视频用 `PageView` 左右滑动选 1/2 枚（第 317-409 行），无版权固定 1 枚（第 410-413 行）。
  - 确认投币 `_onPayCoin()`（第 556-580 行）：动画结束后 `Get.back()` 关闭面板，再回调 `widget.onPayCoin(枚数, coinWithLike)`。
  - "同时点赞"勾选项（第 465-494 行），默认取 `Pref.coinWithLike`，点击写入 `SettingBoxKey.coinWithLike`。
  - 拖拽手势 `_onDragUpdate`（第 528-554 行）：横向切换 1/2 枚，向上滑（dy<-20 像素位移阈值）触发投币；`_isPaying` 标志防重复提交（第 557 行）。
- 落地回调：`CommonIntroController.onPayCoin()`（`common_intro_controller.dart` 第 126-149 行）→ `VideoHttp.coinVideo()`（`http/video.dart` 第 580-616 行）。
  - 有 accessKey 走 APP 端 `Api.coinVideo`（`/x/v2/view/coin/add`），无则走 Web 端 `Api.coinVideoWeb`（`/x/web-interface/coin/add`）+ csrf + `BrowserUa.pc` + referer。
- 今日经验：`UserHttp.coinTodayExp()`（`pay_coins/view.dart` 第 177-182 行），接口 `Api.coinTodayExp`（第 908 行）。
- 接口常量：`http/api.dart` 第 90、95、908 行。

### 账号要求
- 必须登录：`actionCoinVideo` 判断 `isLogin`，未登录 toast `账号未登录` 并 return。
- 依赖 `Accounts.main`（accessKey 或 csrf）与 `GlobalData().coins` 硬币余额。
- `coinTodayExp` 展示"今日 x/50"，每日经验上限 50 属 B 站规则，源码仅展示不校验。

### 失败回滚
- 面板在未发请求前就 `Get.back()` 关闭（`pay_coins/view.dart` 第 575 行），随后 `onPayCoin` 异步执行。
- `onPayCoin` 仅 `res.isSuccess` 时才 `coinNum += coin`、`GlobalData().afterCoin(coin)`、`stat.coin += coin`，以及勾选同时点赞时 `stat.like++`、`hasLike=true`；失败仅 `res.toast()`，**本地计数不变**。
- 副作用：面板"先关闭后请求"，失败时用户停留在视频页，仅见 toast；**已投状态不会 falsely 置位**。
- `GlobalData().afterCoin(coin)` 是本地余额/经验副作用（`common_intro_controller.dart` 第 140 行），失败不会调用。

### VR 防误触
- 投币是**高危不可逆操作**（硬币不可撤回）。源码内置多重闸门：登录校验、余额校验、投币上限、拖拽位移阈值 20 像素、`_isPaying` 单次提交锁。
- 产品约定中"投币"未列入 1.9 秒长停留的显式名单（`README.md` 第 43 行仅点名登录/分享/外部打开/收藏），**建议回归时确认投币是否应纳入长停留白名单**——此项为待决定的产品问题，本次不擅自认定。
- VR 注视场景：拖拽选币依赖 `onHorizontalDrag` / `onVerticalDrag`，注视点击只会走 `_build22` 的 `onTap`；手柄需能映射为等价的"确认投币"事件，桥接层未见实现，待验证。

### 人工验收场景
1. 未登录点投币 → toast `账号未登录`，不弹面板。
2. 登录、余额充足、有版权视频 → 面板可左右滑选 1/2 枚，余额不足的档位灰显且不可点。
3. 转载视频（copyright==2）→ 仅 1 枚固定，`hasCoin` 后再点提示达上限。
4. 勾选/不勾选"同时点赞"，投币成功后分别校验 `stat.coin` 与 `stat.like`、`hasLike` 变化。
5. 投币失败（断网/风控）→ toast 错误，硬币计数与点赞状态保持原样，面板不残留。
6. 双击/连续确认 → `_isPaying` 应保证只投一次。
7. VR：注视选币与投币确认是否符合预期停留时长与冷却，需真机验证。

---

## 4. 收藏夹（Favorite）

### 界面入口
- 组件：`ActionItem`，`icon=star` / `selectIcon=solidStar`，`semanticsLabel='收藏'`，`text=stat.favorite`（`ugc/view.dart` 第 528-542 行）。
- 点按与长按分流：`onTap → showFavBottomSheet(context)`；`onLongPress → showFavBottomSheet(context, isLongPress: true)`。
- 快速收藏开关 `FavMixin.enableQuickFav = Pref.enableQuickFav`（`common_intro_controller.dart` 第 167 行）：
  - 开启 + 点按 → `actionFavVideo(isQuick: true)` 直接加入/移出默认收藏夹。
  - 开启 + 长按 → 打开 `PageUtils.showFavBottomSheet` 选择文件夹。
  - 关闭 + 点按 → 打开选文件夹面板；关闭 + 长按 → 无动作。
- 收藏面板：`FavPanel`（`fav_panel/view.dart`），`initState` 即 `queryVideoInFolder()`；每行 `onTap` 本地翻转 `favState` 并增减 `mediaCount`（第 59-64 行）；底部"完成"按钮触发 `actionFavVideo()`（第 167 行附近）。

### 源码函数与路径
- `FavMixin`（`common_intro_controller.dart` 第 164-295 行）：`showFavBottomSheet`、`queryVideoInFolder`、`favFolderId`、`actionFavVideo`、`updateFavCount`。
- 收藏目标 rid/type：`UgcIntroController.getFavRidType => (IdUtils.bv2av(bvid), 2)`（`ugc/controller.dart` 第 353 行），type 固定 2（视频稿件）。
- `updateFavCount` 在 UGC 控制器实现为 `getStat()?.favorite += count`（`ugc/controller.dart` 第 53-55 行）。
- HTTP：`FavHttp.videoInFolder`（`http/fav.dart` 第 725-743 行，`Api.favFolder = /x/v3/fav/folder/created/list-all`）、`FavHttp.favVideo`（第 636-656 行，`Api.favVideo = /x/v3/fav/resource/batch-deal`）、`FavHttp.unfavAll`（第 659-677 行，`Api.unfavAll = /x/v3/fav/resource/unfav-all`）。
- 接口常量：`http/api.dart` 第 125、127、164 行。

### 账号要求
- `showFavBottomSheet` 判断 `!Accounts.main.isLogin`，未登录 toast `账号未登录` 并 return（`common_intro_controller.dart` 第 209-212 行）。
- `queryVideoInFolder` 使用 `Accounts.main.mid`，`favVideo/unfavAll` 使用 `Accounts.main.csrf`，均为主账号。

### 失败回滚
- 快速收藏：先 `queryVideoInFolder().then(...)`，成功才 `updateFavCount(±1)`、`hasFav.toggle()`；失败仅 `SmartDialog.dismiss()` 不改状态（第 234-253 行）。注意失败分支调用的是 `res.toast()`（此处 `res` 为文件夹查询结果），能给出提示。
- 选文件夹收藏：遍历 `favFolderData.value.list` 生成 `addMediaIdsNew` / `delMediaIdsNew`，成功后 `Get.back()`、`updateFavCount`、`hasFav` 更新并 toast；失败仅 `result.toast()`（第 277-294 行）。
- **已知差异点/风险**：`FavPanel` 行内 `onTap` 会**立即本地翻转** `item.favState` 与 `mediaCount`（`fav_panel/view.dart` 第 59-64 行）。若随后提交失败，面板内该行的勾选态与计数**没有显式回滚代码**，可能出现"面板显示已勾选但服务端未收藏"的不一致。此项为静态审查发现，需回归重点验证。
- 非快速收藏的成功判定 `newVal = addMediaIdsNew.isNotEmpty || favIds?.length != delMediaIdsNew.length`（第 285-286 行）为源码原样，逻辑较绕，建议用多文件夹场景重点验证 `hasFav` 是否正确。

### VR 防误触
- 收藏被 `README.md` 第 43 行明确列为需 **1.9 秒长注视停留**的操作，防误触等级高于普通按钮。
- 点按=快速收藏（或其面板）、长按=选文件夹；VR 下"长按"需手柄/注视长按映射，桥接层未见实现，待验证。
- 提交期间有 `SmartDialog.showLoading('请求中')`，可抑制重复点击；但面板本地勾选态即时变化（见上），VR 下误触一次即改勾选，需靠长停留降低概率。

### 人工验收场景
1. 未登录点收藏 → toast `账号未登录`。
2. 快速收藏开：点按直接加入默认收藏夹并 toast `已加入默认收藏夹`，计数 +1、星标实心；再点按 → `已从默认收藏夹中移除`，计数 -1。
3. 快速收藏开：长按 → 打开文件夹面板；关闭快速收藏后点按 → 打开面板。
4. 面板内勾选多个文件夹 → 点"完成"，校验各文件夹收藏态与总计数。
5. **重点**：勾选文件夹后让请求失败（断网）→ 观察面板勾选态是否残留、返回后 `hasFav` 是否与服务端一致（对照本节"已知风险"）。
6. 多文件夹新增/删除混合场景 → `hasFav` 与收藏计数是否正确。
7. VR：注视收藏按钮需 1.9 秒才触发，冷却期内不重复触发；长按选文件夹是否可用。

---

## 5. 三连（Triple：点赞 + 投币 + 收藏）

### 界面入口
- **没有独立按钮**。三连由"长按点赞按钮"触发：
  - `ActionItem` 构造时 `onStartTriple != null` → `_isThumbsUp=true`（`action_item.dart` 第 21、34 行）。
  - `onStartTriple: introController.onStartTriple`、`onCancelTriple: introController.onCancelTriple`（`ugc/view.dart` 第 501-502 行）。
- 手势分流（`action_item.dart`）：按下走 `onStartTriple` 启动计时，抬起/取消走 `onCancelTriple`。具体由 `ActionItem` 的 gesture 处理调用（本目录未展开其手势实现，按 `TripleMixin` 语义核对）。

### 源码函数与路径
- `TripleMixin`（`ugc/widgets/triple_mixin.dart` 第 68-125 行）：
  - `hasTriple = hasLike && hasCoin && hasFav`（第 22 行）。
  - `onStartTriple()`（第 94-107 行）：`_timer ??= Timer(_duration, ...)`；移动端 200ms / 桌面 255ms 后触发：`HapticFeedback.lightImpact()`；若 `hasTriple` toast `已完成三连`，否则播放 `tripleAnimCtr`（1200ms）完成后 `actionTriple()`。
  - `onCancelTriple([isTapUp=false])`（第 109-118 行）：动画 forward 中则 reverse；若计时器 tick==0 且 `isTapUp` → `actionLikeVideo()`（即短按=点赞）。
  - 动画 `tripleAnimation` 被点赞/投币/收藏三个 `ActionItem` 共享（`ugc/view.dart` 第 495、519、530 行），三连时三者同步抖动。
- 落地：`UgcIntroController.actionTriple()`（`ugc/controller.dart` 第 261-297 行）→ `VideoHttp.ugcTriple()`（`http/video.dart` 第 644-673 行，`Api.ugcTriple=/x/web-interface/archive/like/triple`，Web 端 + csrf + referer）。
- 状态回写：`actionTriple` 依据响应 `response.like/coin/fav` 逐项置 `hasLike`、`coinNum=2`、`hasFav`，并 `GlobalData().afterCoin(2)`、`hasDislike=false`。

### 账号要求
- `actionTriple` 判断 `!isLogin`，未登录 toast `账号未登录` 并 return（`controller.dart` 第 263-266 行）。
- 走 Web 接口，`csrf` 取 `Accounts.main.csrf`（`http/video.dart` 第 655 行）。
- 前置短路：若已 `hasLike && hasCoin && hasFav`，直接 toast `已三连` 不发请求（第 267-271 行）。

### 失败回滚
- `Success` 分支里才逐项改状态；每项用 `response.xxx == true && !当前已选` 双重条件，避免重复计数（第 275-287 行）。
- 特殊提示：若响应中 `coin != true`（投币未成功），即使 like/fav 成功也 toast `投币失败`，否则 toast `三连成功`（第 289-293 行）。**这是一个需要重点回归的分支**：可能"部分三连成功但提示投币失败"。
- 非 Success → `result.toast()`，本地状态不变。
- 动画在 `_timer` 触发后执行；`onClose` 会 `_cancelTimer()` 并 dispose 动画控制器（第 120-125 行），异常退出不残留。

### VR 防误触
- 三连是最高危操作（一次消耗 2 币，不可撤回），源码以**长按 ≥200/255ms**作为强确认闸门，短按只点赞。
- 长按期间有 1200ms 动画可见反馈 + 轻震动 `HapticFeedback.lightImpact()`。
- VR 注视停留：普通注视 1.1 秒已大于长按阈值，理论上注视即可触发三连；**这与"三连应更谨慎"的直觉存在张力，建议在 VR 桥接层为三连单独设更长停留或二次确认**——属待产品决定事项，本次不擅自修改。
- 已三连时 `onStartTriple` 仅 toast 不再发请求，具备幂等保护。

### 人工验收场景
1. 未登录长按点赞 → toast `账号未登录`。
2. 短按点赞（<200/255ms 抬起）→ 仅点赞，不投币不收藏。
3. 长按点赞 → 动画 + 震动 → 三连；校验 like/coin(+2)/fav 三项状态与计数。
4. 已三连后再次长按 → toast `已完成三连` / `已三连`，无重复扣币。
5. **重点**：构造"投币未成功"响应 → 校验是否 like/fav 生效但提示 `投币失败`，确认提示与实际状态是否一致。
6. 长按中抬手取消（onCancelTriple）→ 动画 reverse，不发三连、不点赞。
7. 三连过程中切页/关闭 → 无残留动画、无重复请求。

---

## 6. 稍后再看（Watch Later）

### 界面入口
- 组件：`ActionItem`，`icon=clock` / `selectIcon=solidClock`，`semanticsLabel='再看'`，`text='再看'`（`ugc/view.dart` 第 550-560 行）。
- 点击 → `handleAction(viewLater)`（`ugc/view.dart` 第 554-555 行）。

### 源码函数与路径
- `CommonIntroController.viewLater()`（`common_intro_controller.dart` 第 156-161 行）：
  - `hasLater.value` 为真 → `UserHttp.toViewDel(aids: IdUtils.bv2av(bvid).toString())` 移除；
  - 否则 → `UserHttp.toViewLater(bvid: bvid)` 添加；成功才 `hasLater.toggle()`。
- `hasLater` 初值：`RxBool(args['viewLater'] ?? args['sourceType'] == SourceType.watchLater)`（`common_intro_controller.dart` 第 82-84 行）。
- 切换分 P 时：`onChangeEpisode` 中 `hasLater.value = videoDetailCtr.sourceType == SourceType.watchLater`（`ugc/controller.dart` 第 607 行）。
- HTTP：`UserHttp.toViewLater`（`http/user.dart` 第 170-191 行，`Api.toViewLater=/x/v2/history/toview/add`）、`UserHttp.toViewDel`（第 194-211 行，`Api.toViewDel=/x/v2/history/toview/v2/dels`），均带 `Accounts.main.csrf`。
- 接口常量：`http/api.dart` 第 408、411、414 行。

### 账号要求
- **源码未发现 `viewLater()` 内有显式 `isLogin` 判断**（与点赞/投币/收藏不同）。`common_intro_controller.dart` 第 156-161 行直接发请求，失败由 `UserHttp` 内 `SmartDialog.showToast(res.message)` 提示。
- 依赖 `Accounts.main.csrf`。未登录时 csrf 为空，服务端大概率拒绝并由 toast 提示——**这是静态推断，需运行时确认未登录点"再看"的具体表现（是否先弹登录、还是直接报错）**。属待验证项。
- 使用主账号 `Accounts.main`，非 heartbeat 账号。

### 失败回滚
- `UserHttp.toViewLater/toViewDel` 仅 `code==0` 返回 `Success`，`viewLater` 仅在 `res.isSuccess` 时 `hasLater.toggle()`；失败仅 toast，**图标与状态不变**。
- 防抖：由 `handleAction` 的 `isProcessing` 保证连点只生效一次（第 38-45 行）。

### VR 防误触
- 属普通按钮，按 1.1 秒注视停留 + 1.8 秒冷却处理。
- 有 `handleAction` 单次锁与"成功才翻转"保护，误触后状态不会假成功。
- VR 手柄/注视映射未在 Flutter 侧实装，待验证。

### 人工验收场景
1. **重点**：未登录点"再看" → 观察是提示登录、报错，还是静默；确认无异常崩溃。
2. 登录态点"再看" → toast `yeah！稍后再看`，图标变实心；再点 → toast `yeah！成功移除`，图标复位。
3. 断网/服务端拒绝 → toast 错误，状态不变。
4. 从"稍后再看"列表进入播放再返回 → `hasLater` 应与实际一致（依赖 `sourceType` 与 `viewLater` 入参）。
5. 快速连点 → `handleAction` 只放行一次。
6. VR：注视停留与冷却是否符合约定。

---

## 7. 评论（Reply）

### 界面入口
- **评论不在 `actionGrid` 内**。入口在播放页的 Tab / 面板：
  - 评论 Tab 受 `videoDetailController.showReply` 控制（`video/view.dart` 第 498、2114、2181-2187 行），Tab 文本 `评论`（可带条数）。
  - 面板组件 `videoReplyPanel()` → `VideoReplyPanel`（`video/view.dart` 第 2679 行；`reply/view.dart` 第 25-41 行）。
  - 发表评论按钮：评论区 `FloatingActionButton(Icons.reply)`，tooltip `发表评论`，点击 → `_videoReplyController.onReply(null, oid: aid, replyType: videoType.replyType)`（`reply/view.dart` 第 133-147 行）。
  - 删除评论入口：`reply/widgets/reply_item_grpc.dart` 第 1254-1258 行 `删除评论` 确认弹窗。
- 计数联动：`queryVideoIntro` 成功后把 `stat.reply` 写入 `VideoReplyController.count`（`ugc/controller.dart` 第 155-160 行）。

### 源码函数与路径
- 发表/删除：`VideoHttp.replyAdd`（`http/video.dart` 第 797-842 行，`Api.replyAdd=/x/v2/reply/add`）、`VideoHttp.replyDel`（第 844-865 行，`Api.replyDel=/x/v2/reply/del`），均带 `Accounts.main.csrf`，成功后写/删本地 `GStorage.reply`。
- 列表 / 楼中楼 / 点赞 / 点踩 / 举报 / 置顶：`ReplyHttp`（`http/reply.dart`）：`replyList`（第 21-57 行，`Api.replyList=/x/v2/reply`）、`replyReplyList`（第 59-89 行）、`likeReply`（第 116-138 行，`Api.likeReply=/x/v2/reply/action`）、`hateReply`（第 91-113 行）、`report`（第 181-210 行）、`replyTop`（第 157-179 行）、`replyInteraction`（第 212-233 行）、`replySubjectModify`（第 235-259 行）。
- 接口常量：`http/api.dart` 第 186、192、194、198、202 行。

### 账号要求
- 浏览评论可匿名：`ReplyHttp` 在未登录时用 `NoAccount` + 空 cookie 的 `options`（`http/reply.dart` 第 16-19、29-51 行），走 `/x/v2/reply/main`。
- 发表/删除/点赞/点踩/举报/置顶均为写操作，依赖 `Accounts.main.csrf`（`http/video.dart`、`http/reply.dart` 相应行）。未登录时应由上层 `onReply` 等拦截登录——**该类上层判断不在本次只读范围内，未核验**，需运行时确认。

### 失败回滚
- `replyAdd` 仅 `code==0` 才把新评论序列化写入本地 `GStorage.reply` 并返回 `Success(replyInfo)`；解析异常时 `reportError` 后返回 `Success(null)`（第 824-838 行）——即"请求成功但本地缓存失败"不视为失败，UI 可能不立即显示新评论，需回归关注。
- `replyAdd/replyDel` 失败返回 `Error(message)`，本地缓存不变。`replyDel` 失败统一 toast `请退出账号后重新登录`（第 863 行），提示与真实原因可能不符。
- 评论列表空/失败区分有专门处理（`reply/view.dart` 第 248-257 行），注释说明"评论已关闭/精选后为空"会下发非零总数但无条目。

### VR 防误触
- 发表评论属于输入场景，产品约定强调"确认弹窗和输入"需重视（`01-产品要求与界面对齐.md` 第 14 行）。
- 手柄 X 键专门"打开/关闭评论"（`README.md` 第 35 行），可作为 VR 下的强入口，避免误触。
- 删除评论有二次确认弹窗（`reply_item_grpc.dart` 第 1254-1258 行），具备防误删闸门。
- 发表/删除的具体 VR 交互（软键盘、手柄输入）未见 Flutter 侧 VR 桥接，待验证。

### 人工验收场景
1. 未登录浏览评论 → 列表正常加载（匿名接口）。
2. 未登录点发表/点赞/删除 → 确认是否提示登录、无崩溃（上层登录拦截未核验）。
3. 登录态发表评论 → 成功后本地出现新评论；断网发表 → toast 错误，列表不变。
4. **重点**：发表请求成功但本地解析/缓存失败 → 新评论是否延迟显示或不显示（对照 `Success(null)` 分支）。
5. 删除自己的评论 → 弹确认框；确认后本地与服务端一致；失败时本地评论仍在。
6. 评论点赞/点踩/置顶/举报各一次，校验状态与计数。
7. 评论数为 0 / 评论已关闭的视频 → 显示 `0条评论`，不误报加载失败。
8. VR：手柄 X 开合评论、发表与删除的确认流程。

---

## 8. 与原版 B 站（官方客户端）的差异汇总

> 说明：以下为源码与实现层面的差异，"原版"指官方客户端通行交互；未做与官方 App 的逐版本实测对照。

| 功能 | 本项目（PiliBabel/PiliPlus）实现 | 与原版差异 / 注意事项 |
|---|---|---|
| 点赞 | 有 accessKey 走 APP 接口，否则回退 Web 接口；点赞与点踩互斥 | 官方 App 通常固定走 APP 接口；本实现有 Web 回退，行为更宽容但有风控差异 |
| 投币 | 有版权可投 1/2 枚，转载仅 1 枚；面板拖拽选币、"同时点赞"、今日经验展示 | "同时点赞"默认读取本地偏好、投币前先关闭面板，属第三方客户端增强；投币为不可撤回操作，无撤销确认弹窗 |
| 收藏 | 快速收藏开关：点按=默认收藏夹、长按=选文件夹；`getFavRidType` type 固定 2 | 官方 App 的长按快捷收藏语义相近，但默认启用的"快速收藏"和本地勾选即时翻转 behaviors 有差异（见第 4 节风险） |
| 三连 | 长按点赞触发（200/255ms 阈值），Web triple 接口响应逐项回写；投币未成功时提示"投币失败" | 官方 App 三连通常为双击/长按点赞，语义一致；但"部分成功却提示投币失败"的提示与状态一致性需重点回归 |
| 稍后再看 | `viewLater` 内无显式登录判断；新增/删除用两个不同 Web 接口 | 未登录入口体验与官方可能不同（见第 6 节待验证项） |
| 评论 | 评论独立于互动条，在播放页 Tab；使用 gRPC 条目（`reply_item_grpc.dart`）与预取优化 | 评论入口不在点赞收藏那一行，与原版 App 布局不同；gRPC 列表与官方 Web REST 实现不同，属第三方实现差异 |
| 计数来源 | 点赞/投币/收藏/分享数取 `stat`，评论数由 `stat.reply` 写入 `VideoReplyController.count` | 计数在断网/失败时保持旧值，不做乐观自增，避免"假成功" |
| 合规提示 | `argue_info.argue_msg`（含"AI生成内容"等）走 `uiTx` 国际化（`ugc/view.dart` 第 229-257 行） | 原样下发中文提示且走界面语言，是本地化适配，非功能差异 |
| UI 翻译 | 互动按钮文案统一走 `uiTx`/`uiTxP`（界面翻译服务） | 第三方汉化/翻译增强，官方无此层 |

---

## 9. 待确认事项（需产品/用户决定，本次未擅自处理）

1. **投币是否纳入 VR 1.9 秒长停留白名单**（`README.md` 第 43 行未点名投币）。
2. **三连在 VR 下是否需独立更长停留或二次确认**（当前仅靠 200/255ms 长按，注视 1.1 秒即可触发）。
3. **未登录点击"稍后再看"的预期行为**（先弹登录还是直接报错），源码无显式登录拦截。
4. **收藏面板本地勾选态在请求失败时是否回滚**（`FavPanel.onTap` 即时改 `favState`，未见失败回滚代码）。
5. 上述均为"需要用户/产品决定"的问题，按任务约束写入本文档并标注，**未自行猜测或改动代码**。

## 10. 变更文件

- 仅新建本文档：`docs/VRBili-Handoff/WorkBuddy-review.md`。
- **未修改**任何业务源码（ugc、controller、common_intro_controller、pay_coins、fav_panel、http 均为只读）。
- 未接触密钥与账号，未登录，未发任何写请求，未编译，未提交或推送。

## 11. 回归结论（可执行清单）

按优先级执行，每项均需记录"通过/失败 + 实际现象"：

- [ ] P0 未登录态：点赞、点踩、投币、三连、收藏、稍后再看、发表评论分别验证拦截/提示。
- [ ] P0 成功后状态：点赞 ±1、投币（1/2 枚 + 同时点赞）、收藏计数、三连三项、稍后再看图标。
- [ ] P0 失败回滚：六项操作在断网/接口报错下，本地状态均保持交互前状态（收藏面板勾选态除外，见第 4 节风险）。
- [ ] P1 边界：投币上限（转载 1 枚 / 有版权 2 枚）、硬币不足、今日经验 50 上限展示。
- [ ] P1 三连分支：投币未成功响应时 like/fav 生效但提示 `投币失败` 的一致性。
- [ ] P1 幂等与防抖：已三连重复长按、`handleAction` 连点、`_isPaying` 连投。
- [ ] P1 评论：匿名浏览、发表/删除、空/关闭评论、缓存写入失败分支、删除失败提示准确性。
- [ ] P2 VR：注视停留 1.1s / 收藏 1.9s、冷却 1.8s、手柄 X 开合评论、三连长按在 VR 下的确认强度（后两项待产品决定）。

> 再次强调：以上均为**待人工在可运行环境中的验证项**，本次静态核查无法替代运行时验证。
