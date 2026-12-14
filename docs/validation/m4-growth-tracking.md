# M4 · 成长与投递验收（2026-12-13）

## 交付与边界
本机正式账号版：`http://localhost:18653/#growth/plans`、`http://localhost:18653/#growth/applications`。手工计划与岗位证据分开；一个技能可以有多个任务，一个任务可以关联多个岗位。来源引用从当前账号的复盘/报告读取并保存证据快照，原报告删除不会篡改既有计划。真实投递由本人手动维护；跟进日期只提供站内提示，不发送邮件、不代投。部署是持久化 H2/MySQL 兼容模式，不代表在生产 MySQL 实测。

## 可复现的验收证据
- 后端 `cd backend; mvn test`：54 项通过，0 失败、0 跳过。新增覆盖成长来源跨岗合并与跨账号拒绝、重复采纳和旧 revision 冲突；投递阶段历史、跟进日期、模拟岗位不可登记、冻结材料、取消收藏仍保留申请。另断言模拟面试、材料预览确认另存、复盘重试均不改动已存在的真实申请。
- 前端 `cd web; npm test`：19 项通过。另通过账号版本 Vite 构建。
- 启动专用测试实例 `pwsh -NoProfile -File scripts/start-accounts.ps1 -IsolatedTest` 后，在项目根目录执行：
  1. `python scripts/smoke_m4_accounts.py`：两个合成账号、Edge 浏览器。新建任务、开始、完成、编辑记录、刷新；登记申请、手动改已投递、核对时间线、总览到期数、删除；跨账号不可访问。375px 窄屏无横向溢出。
  2. `python scripts/smoke_account_interviews.py`：使用固定题与真实本机离线复盘，人工确认后在成长页从复盘创建任务并标记完成，来源能回指场次和题号；已登记申请在面试/保存草稿/确认任务/复练后仍保持原阶段、版本和历史。
  3. `python scripts/smoke_accounts.py --port 18655 --mailbox .account-runtime/m3-integration/mailbox`：回归注册、资料编辑、密码重置、账号隔离与导航。以上三项均实跑通过，没有使用真实邮箱或付费模型。
- 本机两个账号库先停止写入并备份到 `.account-runtime/backup-pre-m4-20261213-223718`，随后升级至 Flyway V14。两个本机服务均能打开页面；匿名访问成长、申请和材料选项返回 401；旧单用户工作台仍为 404。浏览器写入测试仅在隔离库执行。

参考项目、取舍见 [M4 设计](../superpowers/plans/2026-12-13-m4-growth-tracking.md)；接口见 [成长计划](../openapi/m4-growth.md)、[投递跟踪](../openapi/account-applications.md)。
