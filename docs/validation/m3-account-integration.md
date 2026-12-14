# 账号版 M3 联调

个人资料、密码重设、岗位收藏、简历版本、面试场次、问答、草稿、复盘状态和确认任务都经过 Spring 并写入关系库；LangGraph 用独立 SQLite 保存执行检查点。当前本机账号启动器使用持久化 H2（MySQL 兼容模式），不是远程生产 MySQL。没有把原型的浏览器存储当作业务库。旧无主历史不自动认领。

## 当前本机交付（2026-12-13）

- 正式账号入口 `http://localhost:18653/`；免真实邮件的验收环境使用 `-IsolatedTest`。正式账号库升级前已离线备份，本次没有新增数据库迁移。
- 真实 Edge + Spring + 持久化 H2 + 本机 Python Agent：用新注册的合成账号选岗、导入 Markdown、固定题问答、草稿刷新、离线复盘、修改后人工确认、第二场手动选择复练重点；在成长页读到一条已采纳的任务。
- 另跑真实 DeepSeek 合成面试：生成首题、查看脱敏回答、保存、结束、授权复盘、等待人工确认、全部跳过；复盘完成且没有多写学习任务。没有使用正式账号或真实简历。
- 账号准备工作台：真实 DeepSeek 合成 JD 对照成功，求职信生成、确认另存、刷新重读成功。验证取消授权不产生报告。测试断言返回模型标识为 `deepseek`，不等于对报告内容做正确性担保。
- 新账号接口：`GET/POST /api/account/workbenches`，本人的 `/{id}` 快照、`/disclosure`、`/gap`、`/materials` 与材料预览/编辑。准备快照与面试上下文分开；删除准备快照不删除面试。`GET /api/account/learning-tasks` 仅返回登录者已采纳任务及来源场次。
- 现行回归：Spring 49 项、Agent 24 项、前端 17 项通过。另跑浏览器双账号测试（网络失败重试、收藏与取消、简历隔离、重置撤销会话）。两个本机账号实例均验证匿名私有接口 401、旧单用户入口 404。进程故障注入与检查点重启的历史独立实测见 [M3 核心验收](m3-end-to-end.md)；本轮没有在正式库上注入故障。
- 浏览器脚本默认不产生模型费用。可选的付费验收仅限隔离端口与合成输入：设置 `CAREER_M3_LIVE_SYNTHETIC=1`，运行 `python scripts/smoke_account_interviews.py --live-interview --live-preparation`。默认离线运行见下方。
- 范围界线：任务完成状态、跨岗位完整成长计划和投递看板属于 M4，并未上线。

## 可重复验收

此前账号接入基线：Spring/Maven 48 项、Python Agent 24 项、前端 15 项均通过，另有本地收件箱 3 项通过；账号与面试两条浏览器链路通过。部署前备份两套账号业务库；更新后两个账号入口均返回 200，匿名面试接口返回 401，旧工作台入口返回 404，两套本机 Agent 健康检查通过。参见[账号面试 OpenAPI](../openapi/account-interview.yaml)。

在两个终端从项目根目录执行，需先安装项目 Python 依赖（浏览器测试额外需要 Playwright 和 Edge）。使用独立端口 18655、独立测试库和 `m3-integration` 本地邮箱，不指向 SMTP。

```powershell
pwsh -NoProfile -File scripts/start-accounts.ps1 -IsolatedTest
# 第二个终端：
python scripts/smoke_accounts.py --port 18655 --mailbox .account-runtime/m3-integration/mailbox
python scripts/smoke_account_interviews.py
```

- 账号浏览器链路：首次完善资料、保存进入主页、再次编辑取消、网络失败重试、双账号隔离、找回密码撤销旧会话、重登。只有断网用例对一次 PATCH 注入网络故障。
- 面试浏览器链路：零收藏选公共岗位、保存 Markdown 简历、固定题、保存草稿后退出并刷新续答、交卷、真实本机 Agent 离线复盘、人工确认、刷新读取任务、第二场显式复练。两场均在同一账号列表可见。
- 后端隔离：外部账号不能选择他人简历，不能拿他人预览 token 建场，不能读写他人草稿、问答、重试或决议；测试并发创建幂等、过期预览、并发草稿版本冲突。
- 对于 DeepSeek，本次不发送真实用户数据或产生付费请求。付费模式的原有合成数据联调、Agent 进程重启恢复记录见 [M3 核心验收](m3-end-to-end.md)，本次不将历史结果记作新的在线调用。三个分支的并行、失败重跑和人工暂停也由 Agent 单测覆盖。
- 账号选择与面试路由字段见 [输入接口](../prototypes/account-interview/m3-account-context.md)、[面试接口](../prototypes/account-interview/m3-account-interviews.md)。M4 的跨岗成长计划及投递跟踪不在 M3 范围。
