# 职迹 · 个人求职辅助平台

当前代码包含 **M2 岗位求职工作台**、**M3 文字模拟面试、可恢复复盘和人工确认**，以及 **M4 技能成长计划与投递跟踪**。技术栈为 Vue 3、Spring Boot、MySQL/Flyway、FastAPI 和 LangGraph。业务数据由 Java 写入关系库（本机账号版使用持久化 H2），Python Agent 负责本地岗位搜索和一次性的模型工作流。

这是个人单机工作台，只绑定 `127.0.0.1`，**不搜索招聘网站、不调用博查、不把导入快照当作实时在招**。暂不包含 PDF/DOCX、语音面试和自动投递。

## 账号版：本机注册和登录

这是与旧工作台分开的多账号功能，默认使用本地测试邮件，也支持显式启用 QQ SMTP 发送注册和找回密码验证码。Windows 需要 Java 21、Maven 3.9、Node 22.12+、Python 3.12 和 PowerShell 7。在项目根目录执行：

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r agent/requirements.txt
pwsh -NoProfile -File scripts/start-accounts.ps1
```

打开 `http://127.0.0.1:18652/`，选择「注册」，输入虚构的 `@qq.com` 地址并获取验证码。双击 `scripts/open-test-mailbox.cmd` 打开独立的本机开发收件箱取码，设置**平台密码**。不要分享收件箱入口或使用 QQ 密码。启动脚本会启动本机 Agent；已有专用 Python 环境可以传 `-AgentPython <python.exe绝对路径>`，无需重复安装。固定题和离线复盘不需要模型密钥。

支持刷新续登、修改个人资料、退出和重置密码。重置会撤销该账号的全部旧登录。账号版使用独立的岗位、简历及面试接口，不开放无主的旧单用户接口。`.account-runtime/` 保存独立的 H2 业务库、SQLite 复盘检查点、私有内部令牌及页面，已忽略 Git。不要把本模式作为公网服务。

**用真实 QQ 邮箱验证**：将发件邮箱的 SMTP 授权码（仅授权码一行）放到 `.secrets/qq-smtp-authorization.txt`，发件地址可单独放到 `.secrets/qq-smtp-sender.txt`。整个 `.secrets/` 已被 Git 忽略；不要把授权码填进网页、命令行参数或前端环境变量。运行：

```powershell
pwsh -NoProfile -File scripts/start-accounts.ps1 -MailMode smtp -SenderEmail '替换为发件人的QQ邮箱'
```

若配置了发件地址文件，可省略 `-SenderEmail`。打开 `http://localhost:18653/`，用你能收信的 `@qq.com` 地址注册，在真实邮箱里取验证码。之后凭邮箱 + **平台密码** 登录；不是 QQ 单点登录，无需 IMAP，更不会读取用户收件箱。发信失败不降级到本地收件箱。SMTP 模式使用 `.account-runtime/smtp/` 中独立的数据库和页面，不继承在测试收件箱注册的账号；测试版仍在原端口。请勿将本地收件箱和测试库用作真实邮箱身份验证。

首次注册后点「保存并进入求职总览」，可选字段可留空。后续登录默认进入总览；从右上角「账号资料」修改资料或退出。岗位库、我的简历、岗位匹配、求职材料、模拟面试和成长记录都有独立入口。账号资料以服务端为准，不放在浏览器持久存储中。

岗位匹配与求职材料：在岗位库收藏岗位并保存一份简历后，进入对应模块，选择岗位和简历版本以建立快照。快照仅本人可读。分析前可检查脱敏输入并取消；材料需在预览后确认另存，不改主简历。「成长与进度」可以按技能维护学习计划，关联多个岗位报告和已确认复盘的证据；可手动登记真实申请、记录跟进日期与阶段时间线。详见 [M4 验收记录](docs/validation/m4-growth-tracking.md)。

接口与验收见 [账号 OpenAPI](docs/openapi/account.yaml)、[验收清单与结果](docs/validation/account-phase1-checklist.md)。

### 从工作空间进入模拟面试

1. 保存个人资料 → 导航「模拟面试」→「开始新面试」，从公共岗位库或本人的收藏选择岗位。内置岗位逐条标为模拟样例，不代表真实在招。公共数据可共享，自己补写的 JD 不回写公共岗位。
2. 选择本人简历版本，或进入「导入或编辑我的简历」，从 Markdown 或模板保存新版本。选固定题或 DeepSeek；开练时固定岗位和简历，只有明确同意才向 DeepSeek 提交预览的资料。
3. 生成题目后可以「保存草稿并退出」，之后从列表继续。草稿不作为复盘证据。提交至少一个回答后结束面试，选择离线或已授权的 DeepSeek 复盘。三路完成后必须由本人确认，才会写入学习任务。下一场使用相同冻结上下文时才可显式选择复练重点。

运营者可选择向本机账号库另行导入**已获授权**的 M1 格式 CSV：启动前设置 `CAREER_AUTHORIZED_JOB_FILE`、`CAREER_AUTHORIZED_JOB_SOURCE`、`CAREER_AUTHORIZED_JOB_DATE`（YYYY-MM-DD）、`CAREER_AUTHORIZED_JOB_RIGHTS` 和 `CAREER_AUTHORIZED_JOB_CONFIRMED=true`。不自动导入 `.job-sources` 里的岗位线索，也不把普通账号开放为数据管理员。

验收方式见 [账号版 M3 联调](docs/validation/m3-account-integration.md)。

## 快速体验（旧单用户工作台）

启动后打开 `http://127.0.0.1:5173/`，点击「导入模拟数据并搜索」。样例公司与岗位均为虚构。页面会显示「全国 Java 后端实习，优先 Spring Boot」的两轮查询和新增匹配；再试「杭州 Java 开发校招」，核对外地岗位和校招渠道未知岗位不会混入严格匹配。收藏一条「待补 JD」岗位，进入「已存岗位」补充任职要求。搜索结果和收藏页都可以取消收藏；如果有补录，确认后会一起删除该条补录，但不会删除原始岗位。

打开「简历中心」导入 [合成 Markdown 简历](samples/m2/resume-demo.md)，也可用「校招通用 / 研发项目 / 实习经历」任一模板新建。可直接点击右侧简历的标题、段落和列表来编辑，也能添加、删除经历条目。切换排版不会改正文，应用修改后再保存版本。不用会 Markdown；如需编辑表格或复杂格式，可展开左侧「高级编辑」。在「已存岗位」选择已补齐 JD 的岗位，点击「打开求职工作台」，选定简历版本后建立工作台。「岗位对照」可逐条或全部对照岗位原文与简历证据，定位旧版本原文，再按需生成简历要点或求职信；预览确认另存才会产生材料记录，编辑材料不会更改主简历。取消收藏不会删除已建立的工作台。

在已建立的岗位求职工作台中打开「模拟面试」。**固定题练习**是通用 Java 后端题，不联网、不需要模型；**DeepSeek 面试**在用户授权后按冻结 JD 和简历生成问题。回答预览脱敏后单独同意，仅保存到本地，点击「生成下一题」才调用模型。刷新可续答已保存的进度，未提交草稿不保存；生成失败不丢回答。若要本地试用而不产生费用，优先选固定题。结束后可选择离线或在线复盘，在技术正确性、表达结构、岗位覆盖三路结果齐全后，勾选、修改或跳过学习建议。分支失败后可恢复同一运行，已保留结果不会重新评估。确认的学习任务可在同一工作台的新面试中显式选为复练重点；默认不读旧会话。参见 [M3 验收记录](docs/validation/m3-end-to-end.md)。
CSV 空白模板、合成样例在 [samples/](samples/) 及页面中提供。只导入允许保留原文、检索和展示的真实岗位文件，不接收限制场景未覆盖的授权，不上传个人联系人、凭证或简历。导入失败不留下半批数据。

## 本地启动（Windows PowerShell）

需要 Java 21、Maven 3.9、Python 3.12、Node 22.12+ 和可用的 MySQL 8。请用一个单独的数据库和应用账号；以下为数据库管理员执行的示例（替换密码，不把真密码保存到项目里）：

```sql
CREATE DATABASE career_m1 CHARACTER SET utf8mb4;
CREATE USER 'career_m1'@'127.0.0.1' IDENTIFIED BY '<replace-with-your-local-password>';
GRANT ALL PRIVILEGES ON career_m1.* TO 'career_m1'@'127.0.0.1';
```

在项目根目录开三个终端：

**1 · Java 业务 API（8080）**

```powershell
$env:CAREER_DB_PASSWORD = Read-Host -MaskInput 'MySQL 应用账号密码'
# 如端口、库名或账号非默认值，设置 CAREER_DB_URL、CAREER_DB_USER。
mvn -f backend/pom.xml spring-boot:run
```

**2 · Python Agent（8011）**

```powershell
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r agent/requirements.txt
$python = (Resolve-Path .\.venv\Scripts\python.exe).Path
Set-Location agent
& $python -m uvicorn career_agent.main:app --host 127.0.0.1 --port 8011
```

面试复盘使用 **单个 Python Agent 进程**和本地 SQLite 检查点。默认写入仓库下已忽略的 `.m3-runtime/review.sqlite`，也可设 `CAREER_REVIEW_DB` 为稳定的绝对文件路径。重启时不要改动路径；备份时同时保管业务 MySQL、检查点及其版本。离线复盘同样需要本地 Java→Agent 令牌，但不需 DeepSeek 密钥；初始化内部令牌见下方。
**3 · Vue 界面（5173）**

```powershell
npm --prefix web ci
npm --prefix web run dev
```

端口默认值：`CAREER_PORT=8080`、`CAREER_AGENT_URL=http://127.0.0.1:8011`；Python 和 Vue 的 `CAREER_BACKEND_URL=http://127.0.0.1:8080`。若改端口，应同时更新依赖它的服务配置。不要把本地端口转发到公网。停止演示时在各终端按 `Ctrl+C`；数据库的生命周期由操作者管理。

## 启用 DeepSeek（选配）

不开启模型也能导入、搜索、收藏、维护主简历和创建工作台。要使用差距分析或材料生成，在项目根目录执行：

```powershell
.\.venv\Scripts\python.exe scripts/init_m2_agent_secret.py
notepad .secrets/deepseek-api-key.txt
```

初始化脚本会创建独立的本机 Java → Agent 内部调用令牌；两项文件都不会上传。若用 `CAREER_AGENT_AUTH_FILE` 改路径，两端都要设置同一个绝对路径。将有效的 DeepSeek 密钥存为一行纯文本，不带引号。`.secrets/` 已被 Git 忽略，可以用 `git check-ignore .secrets/deepseek-api-key.txt` 核对；不要把密钥粘贴到聊天、命令参数或提交中。可在 Python Agent 启动前通过 `CAREER_DEEPSEEK_KEY_FILE` 设定其他本地文件路径，优先采用仓库外的路径。默认模型为 `deepseek-flash`，也可用 `CAREER_DEEPSEEK_MODEL=deepseek-v4-pro` 显式选择其他受支持模型。每次调用会读取文件；未设置密钥时不发送资料，不伪装为 AI 已生成。

**确认与隐私：** 每次在线分析和材料生成都先展示脱敏片段预览，并需要确认，选中的冻结简历/JD 文本会发到 DeepSeek，可能产生费用。M1 的导入许可只覆盖本地使用；对于非模拟岗位，需要另外确认岗位来源允许向 DeepSeek 提交此 JD，否则不要继续。差距分析正常使用两次请求，材料生成一次；不自动重试。程序会遮盖常见邮箱、中国大陆手机号和 18 位证件号，但不保证移除所有敏感信息，请自行先做脱敏。材料中的选句和引用来自脱敏后的输入；来源引用有效不代表模型的语义判断准确。真实 API 和模型质量验收状态见下方验收记录。

## 运行验证

```powershell
mvn -f backend/pom.xml test
$python = (Resolve-Path .\.venv\Scripts\python.exe).Path
Push-Location agent
& $python -B -X utf8 -m unittest discover -s tests -v
Pop-Location
npm --prefix web test
npm --prefix web run build
# 三个服务已启动，且使用空白专用测试库时，执行端到端冒烟测试；它会写合成岗位和收藏。
& $python -B -X utf8 scripts/smoke_m1.py
```

[M2 实施计划](docs/superpowers/plans/2026-12-12-m2-job-workbench-plan.md) · [M2 体验改版验收](docs/validation/m2-resume-experience-results.md) · [M2 初版验收与替身冒烟复现](docs/validation/m2-acceptance.md) · [M1 设计](docs/superpowers/specs/2026-12-12-m1-import-job-search-design.md) · [M0 复盘实验](docs/validation/graph-recovery-results.md)。岗位搜索的自然语言使用**受限的确定性解析器**支持已验证的 Java 后端/Java 开发、实习/校招、全国/单城市和 Spring Boot 排序偏好。LangGraph 运行实际查询图，岗位搜索不调用模型。真实授权文件及在线自动采集均需另做验收。
