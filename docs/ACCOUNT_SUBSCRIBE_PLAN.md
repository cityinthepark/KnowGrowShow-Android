# 订阅购买页 + 删除账号 + 账号页重做（Android）

制定：2026-11-19。iOS 对照：`SubscribeView` / `SubscriptionStore` / `AccountSettingsView` / `DeleteAccountSheet` / `CloudAccountService.deleteAccount`（iOS main）。
共用契约：`subscriptions/{uid}`（见 [SUBSCRIPTION_RETENTION_PLAN.md](SUBSCRIPTION_RETENTION_PLAN.md) §3、§6 付费墙、§10、§11）。

## 1. 范围

| # | 内容 | 说明 |
|---|------|------|
| 1 | 订阅购买页 + Google Play Billing | 一个月付商品；购买带 `obfuscatedAccountId = Firebase uid`；购买结果**不在设备上信**，只有后端写 `subscriptions/{uid}` 后才变 `active`（和 iOS 一样轮询刷新） |
| 2 | `store` 字段 | `subscriptions/*` 客户端不可写（规则 `write: false`），所以"写 `store`"是后端（Google Play 实时通知那一路，§10，**还没做**）的事，值为 `google_play`（Apple 为 `app_store`）。安卓客户端：**读** `store`，用于"其他商店"提示和购买入口判断，并存进本地缓存 |
| 3 | 购买入口规则（§6 付费墙） | 没文档 / `expired` → 允许；`active` 且离 `expiresAt` ≤ 30 天 → 允许（续订窗口）；`active` 且 > 30 天 → 不允许；未知 → 不显示。`store` 不是 `google_play` 的 active 订阅：提示"订阅来自 App Store，请到那里管理" |
| 4 | 删除账号 | 和 iOS 同一套安全顺序：重新验证 → 写"进行中"标记 + 暂停同步 → 清空云端并**回读确认** → 把本机数据标记为待上传 → 删 Firebase 账号 → 本机退出登录 → 回欢迎页。**本机笔记等数据保留**（2026-11-20 改：删除账号只删云端和账号；重新注册后本机数据上传到新账号）。对话框**新增**一句："不会取消 Google Play 订阅，请到 Google Play 自己取消"，附"管理订阅"链接。后端清理函数 `cleanupAfterAccountDeleted`（删 `private/{uid}`、`subscriptions/{uid}`、残留的 `users/{uid}` 和缩略图）已部署，2026-11-20 真机删除一个测试账号验证过 |
| 5 | Apple 隐藏邮箱提示 | iOS 只在"apple.com 已关联且没有任何邮箱"时提示。安卓同样，并多处理一种：邮箱是 `@privaterelay.appleid.com` 时提示"这是 Apple 的隐藏邮箱，邮件会转发到你的真实邮箱"（iOS 现在对这种情况什么也不说，见 IOS_ISSUES Q1） |
| 6 | 账号页重做 | 保留 iOS 的信息与顺序，换成 Material 卡片，见 §3 |

## 2. 实现要点

- **Play Billing 9.1.0**（`billing-ktx`，已在本机 Gradle 缓存里）。`BillingPort` 接口包住 `BillingClient`（查商品、发起购买、恢复=查已有购买、确认购买、监听购买更新），单元测试用假实现。
- 商品 id：`stoneofhope.subscription.monthly`（原 iOS 占位 id 48 字符，超过 Play 的 40 字符上限，Android 改用短 id）（Play 后台建同名订阅，一个基础方案）。免费试用天数取自商品的免费试用优惠阶段。
- 购买成功必须 **acknowledge**（3 天内不确认 Google 会退款）；确认后轮询 `subscriptions/{uid}` 最多 8 次 × 2 秒，`active` 就关页。待处理（`PENDING`）显示"等待批准"。
- 购买页：全屏页面（路由 `subscribe`）；登录成功且没有有效订阅时自动弹一次（对应 iOS `promptRequested`），"暂不订阅"= 关页。
- 删除账号的重新验证：Google（生产）；调试版另有邮箱+密码（只为在模拟器里能测）。Firebase 要求"最近登录"，所以先 reauthenticate 再动数据。
- 本机数据**不再清除**（2026-11-20 改；旧版会清笔记、评论、标签等）：删完账号后调用 `CloudSync.resyncAfterCloudClear`（清掉软删除记录、全部标记待上传、重置拉取游标），再退出登录并回到欢迎页；之后注册的新账号首次同步会把本机数据传上去。
- 云端清空集合 = 同步用的 12 个集合 + `devices` + `settings` + `meta`（对应 iOS `CloudDataWipeService.userScopedCollections`，含 M9）+ Storage 缩略图。

## 3. 账号页（已登录）

```
[顶栏] ← 账号
┌ 个人信息卡 ──────────────────────┐
│ (首字母头像)  登录方式：Google     │
│              邮箱（可多行，可选中） │
│ 提示（Apple 隐藏邮箱 / 无邮箱）    │
└──────────────────────────────────┘
┌ 订阅卡 ──────────────────────────┐
│ 订阅   [有效 / 已到期 / 无] 状态标签│
│ 到期/续订日期、扣款失败提示        │
│ （过期/清理横幅同文案）            │
│ [订阅] 或 "订阅来自 App Store…"    │
│ [管理订阅（Google Play）]          │
└──────────────────────────────────┘
关联设备（和现在一致：本机标签、移除、可能不活跃）
┌ 危险操作 ────────────────────────┐
│ 退出登录（描述：数据都留着）       │
│ ───────                           │
│ 删除账号（红色，描述：不可恢复）   │
└──────────────────────────────────┘
```
未登录：说明卡 + "注册账号"按钮 + 脚注（不变）；若有未完成的删除，多一个"继续删除账号"。

**和 iOS 对齐（iOS 仓库本次不改，列给你定）**：iOS 现在是一整页 `List`，顺序与安卓相同（登录方式 → 邮箱 → 订阅 → 设备 → 退出 → 删除）。建议 iOS 以后补三处，让两端信息一致：订阅行显示到期/续订日期；删除账号确认文案加"不会取消订阅，请到 App Store 自己取消"；Apple 隐藏邮箱地址也给提示。

## 4. 没有验证 / 要你知道的

- Google Play 购买**不能在模拟器里真买**（需要 Play 后台建好应用、商品、测试账号，并上传内部测试包）。本次验证：单元测试（假 `BillingPort`）+ 模拟器上看购买页、"商品不可用"状态、入口规则；真购买放进 [REAL_FIREBASE_CHECKLIST.md](REAL_FIREBASE_CHECKLIST.md)。
- 后端 Google Play 一路（RTDN + 查订阅 API + 写 `store: google_play`）是 Firebase 仓库的活，没做；在那之前买了也不会变 `active`。
- 删除账号时客户端删不掉 `private/{uid}/secureKeys/noteKey` 和 `subscriptions/{uid}`（规则不允许）。后端已写好 Auth 账号被删时的清理触发器 `cleanupAfterAccountDeleted`（2026-11-20，KnowGrowShow-Firebase，**已提交、尚未部署**）：账号删除后补删这两处、`users/{uid}` 残留和缩略图；客户端不用改。同时 `playRtdn` 写订阅前先确认 Auth 用户还在，已删账号的续订通知不会把记录写回来（部署前要给 `play-billing` 加 Firebase Authentication Viewer 角色）。

## 5. 实现与验证结果（2026-11-19）

- 代码：`data/subscription/{BillingPort,SubscriptionStore}.kt`、`SubscriptionState.store` + `SubscriptionPurchaseRules`、`data/account/AccountDeletion.kt`（`AccountDeleter`）、`ui/subscription/SubscribeScreen.kt`、`ui/account/{AccountScreen,AccountPresentation,AccountViewModel}.kt`、`PersonalDataDao`（本机个人数据清除）。
- 单元测试：`SubscriptionStoreTest`（购买带 uid、确认购买、只信后端写的文档、待处理 / 取消 / 失败、恢复、外部购买）、`SubscriptionPurchaseRulesTest`（付费墙表、其他商店、`store` 读取与缓存、ISO 周期、Apple 邮箱提示、订阅行）、`AccountDeletionTest`（顺序、离线、选错账号、清不干净可重试、需要重新登录、会话过期后重试、被杀后启动补清、重新登录会收掉未完成的删除）。全量 586 个通过。
- 模拟器（Medium_Phone_API_36 + 备用端口 Firebase 模拟器）：登录后自动弹订阅页；无商品时 ~10 秒后提示"暂时无法订阅"；`active`/`expired`/`app_store`/无文档四种账号页状态；订阅变 `active` 后同步开始；删除账号走完全程（云端 users 下清空、Auth 账号清零、本机笔记清掉、回欢迎页）。
- 没验证：真实 Google Play 购买（见 §4）；Google 登录的重新验证（模拟器里是调试用邮箱密码）；Apple 隐藏邮箱提示只有单元测试（安卓端没有 Apple 登录，要 iOS 账号登录才会看到）；被中断的删除在界面上的"继续删除账号"按钮只有单元测试，没在模拟器里点过。
- 修过一个自己的 bug：登录后弹订阅页的效果会被"消费标志位"取消（模拟器上发现）；Play 连接挂起时商品加载加了 10 秒超时。
