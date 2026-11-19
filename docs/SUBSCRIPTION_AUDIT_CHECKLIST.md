# 订阅 / 登出 / 数据保留：审核清单

背景见 `SUBSCRIPTION_RETENTION_PLAN.md`。iOS 实现在 KnowGrowShow 仓库分支 `claude/ios-subscription-333982`（提交 `1ce7c9e`、`3146176`，未合并）。
已定：不用 RevenueCat；不用服务器推送；提醒由各端读 `subscriptions/{uid}` 后本机显示。

## A. 数据安全（最重要）

（A、B 块已勾选的对应 Android 实现，iOS 已先行验证。Android 没有"删除账号"，该项未做。）

- [x] 登出**不会**删云端任何数据、不会让其他设备掉线。全仓库搜不到登出路径调用 `deleteAllCloudData` / `endCloudSession`。
- [ ] 只有"删除账号"会清云端，且仍走原来的 pendingWipe 标记，被杀进程后能续完。
- [x] 云端被重置（epoch 变化）且订阅 `active` → 原地重传，不登出；其他情况（无文档、未知、`expired`）仍按旧行为登出。读订阅失败/离线时按"未知"处理，不能误当成 `active`。
- [x] 原地重传前清掉"已同步墓碑"，并重置拉取游标和 peer 水位；重传用稳定文档 id，不产生重复。
- [x] 本机登出保留 epoch、拉取游标、peer 水位、墓碑；重新登录同一账号能接着同步。

## B. 订阅状态读取与同步暂停

- [x] 只有 `active`（含试用）才同步；没有文档、`expired` 都暂停同步（2026-11-12 改）；`purgeAfter` 倒计时正确（向上取整天，过了为 0）。
- [x] `purgedAt` 已设 → 显示"云端已清除，续订后会重新上传"。
- [x] 暂停原因区分"用户登出"和"订阅过期"。订阅过期的暂停只由订阅恢复解除；用户登出的暂停不会被订阅状态改动。
- [x] 续订后（文档回到 `active`）自动恢复同步，不需要重新登录。
- [x] 离线 / 只有缓存时，"缓存里没有文档"不会被当成"没订阅"而解除暂停；上次已知状态会被缓存。
- [x] 登录后第一次同步前先读一次订阅状态（过期的账号不能先传一轮）。
- [x] 监听按用户切换正确重建，登出后移除监听。

## C. 后端（Firebase 仓库，分支 `claude/direct-store-subscriptions`，提交 fa56528，未推送、未部署）

- [x] 写 `subscriptions/{uid}` 只有云函数；规则只允许本人读（模拟器里实测：读自己 200、写自己 403、读别人 403）。`users/{uid}/meta/billing` 本人可读写（`users/{uid}/**` 规则覆盖，并单独写了一条）。
- [x] Apple 通知（V2）：`appleNotifications` 用 `@apple/app-store-server-library` 验 JWS，用 `appAccountToken` 经 `collectionGroup('meta')` 找 uid，找不到不写、返回 200（模拟器实测）。**未验证：真实 Apple 签名/证书链**——模拟器里用 `alg: none` 的 JWS 绕过（仅模拟器）；没用 Sandbox 通知试过；`APPLE_APP_ID` 未填。
- [ ] Google：`playRtdn` 只有骨架和接口（`obfuscatedAccountId` = uid → 查 Play API → 写），`fetchPlaySubscription` 未实现，待办清单在 `functions/src/googlePlay.ts` 顶部。
- [x] 事件到期时间早于文档里的 `expiresAt` 时忽略（跨商店、旧周期的迟到事件）；只有同商店的退款/撤销可以缩短。单元测试 + 模拟器实测。
- [x] 事件重复 / 乱序不会把状态写坏（事务内；单元测试 25 个全过 + 模拟器实测）。
- [x] 清理任务：过期满 30 天才清；清理前再确认仍是 `expired`；清理后写 `purgedAt` / `lastPurgedAt`；**保留** `users/{uid}/meta/billing`、noteKey、Auth（模拟器实测 购买→过期→清理→续订）。
- [x] 已删除 `sendExpiryReminders` / `deliverReminder` / `notified` 字段写入 / `revenueCatWebhook` 及 `REVENUECAT_WEBHOOK_AUTH`；保留 `subscriptionRetentionDaily`。（旧文档里残留的 `notified` 字段下次写入时会被覆盖掉。）
- [ ] 密钥、Blaze 升级、Apple 通知地址配置（上线前清单）：Blaze；Apple 根证书；`APPLE_APP_ID`；App Store Connect 填通知地址并发测试通知；部署 `meta.appAccountToken` 的 collection group 索引（`firestore.indexes.json` 已加，**未部署**）；规则未部署。
- 还没验证：线上 Firestore 里 collection group 反查是否确实需要上面的索引；退款/宽限期的映射只按 Apple 文档写，没有真实通知样本；iOS 客户端写的 `meta/billing.appAccountToken` 是 UUID 字符串（后端大小写两种都查）。

## D. 付费墙（还没做，做时对照）

- [ ] 没文档 / `expired` → 可买（注册后弹订阅页）；`active` 且离到期 > 30 天 → 不可买；≤ 30 天 → 可买。30 天是常量。
- [ ] 点购买前先刷新一次订阅状态。
- [ ] 当前平台与文档的 `store` 不同时给一句提示。
- [ ] 购买时带上 uid（Apple `appAccountToken` / Google `obfuscatedAccountId`）。
- [ ] "删除账号"界面提示不会取消订阅（后端 `deleteAccount` 也还没写）。

## E. 各端一致性

- [x] Android 的登出、订阅监听、重置处理与 iOS 行为一致（2026-11-12，Android 分支 `claude/modest-edison-bd9b1d`，对照 iOS 提交 `953eb6f` 的"只有 active 才同步"）：`AccountService.signOutKeepingLocalData` 只做本机退出并尽力删设备行；`SubscriptionService` 监听 `subscriptions/{uid}`（unknown / none / subscription 三态）；`CloudSync.reconcileAccountEpoch` 在订阅 `active` 时原地重传。单元测试：`SubscriptionRetentionTest`、`AccountCloudTest`。
- [ ] 网页读 `subscriptions/{uid}`，显示状态与提醒。
- [x] 三种语言文案；Account 页登出说明与实际行为一致（Android 已删"登出并清空云端"整套）。
- [x] Android 模拟器手动验证（Auth 9099 / Firestore 8080，REST 写 `subscriptions/{uid}`；那一轮是"没文档照常同步"版本，之后改成"只有 active 才同步"，改动只有单元测试覆盖）：`expired` → 横幅出现在导航栏上方、返回键可点、点一下消失、Account 订阅行"已到期"、同步暂停且账号仍显示已登录；`purgedAt` 有值 → 换成"云端备份已清除"文案；回到 `active` → 不重新登录自动恢复同步；登出 → 设备行删除（6→5）、云端 epoch 与其他设备保留、本机 epoch 保留。
- [ ] Android 未看：深色模式、小屏下的横幅；"没有文档"在模拟器上的表现；云端被重置的流程只有单元测试。

## F. 测试与遗留

- [ ] iOS 单元测试通过：`SubscriptionStateTests`、`SubscriptionSyncPolicyTests`、`LocalSignOutAndResetTests`、`LocalizationGapTests`。
- [x] 模拟器端到端（2026-11-11，iOS，Auth/Firestore/Functions 模拟器）：购买 → 过期（横幅 + 停同步）→ 清理（云端归零，暂停期间没有重建）→ 续订（不登出、横幅消失、2 条笔记重传、设备行重建）→ 登出（设备行删除，笔记和 epoch 保留）。
- [ ] 完整测试套件里有 3 个失败，疑似无关，需要对照基线确认：`BibleReferenceValidatorTests`（两个）、`FlashcardStressTests`（一个）。
- [x] 横幅位置已看过并修正（原来盖住二级页返回键，现在放在导航栈上方）。深色模式、小屏仍未看。
- [x] 登出后设备行：已确认应用会删，之前残留的是我测试探测写的。
- [ ] 隐私政策、已删除的 RevenueCat 相关配置和说明是否清理干净。
