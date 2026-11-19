# KnowGrowShow 项目进度（2026-11-14）

各工作线的现状、分支、下一步。每个会话做完一轮，更新自己那一块。新开聊天先读这份。
订阅方案细节见 `SUBSCRIPTION_RETENTION_PLAN.md`，审核要点见 `SUBSCRIPTION_AUDIT_CHECKLIST.md`。

## 1. 订阅

规则：只有 `subscriptions/{uid}` 为 `active`（含试用）才同步；没有文档或过期都只在本机；到期 30 天后清云端数据。
不用 RevenueCat，不用服务器推送；Apple / Google 通知直接进 Cloud Function，各端读文档自己提醒。

| 部分 | 状态 | 位置 | 下一步 |
|---|---|---|---|
| iOS 客户端 | 完成，已合并 main（`6aeb123`），未推送 | iOS 仓库 `main` | 沙盒真机购买；TestFlight build |
| Android 客户端 | 同步规则完成，购买页未做 | 分支 `claude/modest-edison-bd9b1d`（`1c94407`） | 等 iOS 定型后做购买页、`store` 字段、可购买判断 |
| 后端 Cloud Functions | Apple 通知 V2、清理任务完成；Google 只有骨架；已在本地 `main`（`9a8d5af`），未推送、未部署 | `KnowGrowShow-Firebase` | 见下方上线前清单 |
| App Store Connect | 订阅群组 StoneOfHope、产品 Monthly 已建，元数据已补齐（美国/加拿大/台湾，4.99，一个月免费，家人共享关闭，只在 App Store 售卖） | App Store Connect | 等 Paid Apps 协议 |

**卡点：收款信息。** 公司银行账户已申请，约 5 天审批（2026-11-13 起算）。之后在 Business 里填银行、联系人、税表（W-8BEN-E，适用协定税率请先问会计），Paid Apps 协议变 Active。

**首个订阅必须随新 App 版本一起提交审核**，不能单独提交。

**上线前清单**
- [ ] Paid Apps 协议 Active
- [ ] 沙盒真机购买走通；后端用 Apple 沙盒通知验证真实签名（模拟器里签名是绕过的）
- [ ] Firebase 升级 Blaze；`firebase deploy` 只部署指定函数（不要整体部署 functions）
- [ ] App Store Connect 填通知地址（V2）；生成 API 密钥
- [ ] Google Play RTDN 做完（目前只有骨架）
- [ ] 隐私政策更新（去掉 RevenueCat 说明，写明保留 30 天）
- [ ] 提交审核：把 Monthly 随新版本一起提交

**没验证过的**：真实 Apple 签名、真实购买、Google 全部、深色模式和小屏下的横幅。

**已定的小决定**：不开家人共享（订阅绑个人账号，开了不能关）；大陆中文版是另一个免费 build，不含云同步和 YouTube，不加订阅，也不在这个产品里加中国大陆地区。

## 2. Realm → GRDB（iOS 数据库迁移）

- 方案：分阶段替换。阶段 A 先给每张表加值类型和仓库层，视图和同步不再直接碰 Realm；之后写 GRDB 实现，用同一套测试对比；最后写导入器一次切换，发布 1~2 个版本后才移除 Realm。
- 要求：主键多为 `ObjectId`，同步用其十六进制字符串当 Firestore 文档 id，新库必须原样保留。
- 进度（按子会话自己的汇报）：17 张表中 14 张有了仓库层，最新提交 `46cf3b7`，分支 `claude/realm-backup`，未合并 main。还没做：讲道的视图、视频、笔记、评论。
- 测试（子会话自己报）：全量 539 通过，6 个失败与基线相同，中国版构建通过；没有人重跑过。
- 设计文档在 iOS 仓库 `docs`。
- **iOS 代码目前归这条线，其他会话不要碰。**

## 3. 待办与风险

- 完整测试套件里有 6 个失败（基线）：`CryptoSessionTests` 4 个（`testKeychainRoundTrip`、`testLoadKeyUnlocksSession`、`testLoadedKeyEncryptsPerContractVector`、`testLockClearsSession`）、`NoteBodyCryptoTests.testEncryptDecryptRoundTrip`、`FlashcardStressTests.test_AddFlashCard_withoutDownloadedVerse_usesOnDemandFallback`。原因未查（加密类疑与模拟器 Keychain 有关，仅为猜测；11-12 在订阅分支上失败的是另外 3 个，说明可能和环境有关）。**决定：迁移完成后再查**，迁移期间保持"失败清单与基线相同"。查的时候在 main 上用干净模拟器跑一遍。
- 订阅后端和 iOS 的提交都没有推送到远端。
- Firebase 仓库工作区里还有别的会话未提交的 YouTube 相关改动，不属于订阅。

## 4. 会话对照

- 订阅：iOS 订阅与总协调（本会话）、`android-subscription`、`backend-subscription`、`subscription-design`（早期设计）
- Realm：`ios-realm`（调研，状态为失败，不影响结果）、`realm-phase-a`（逐批实现）
