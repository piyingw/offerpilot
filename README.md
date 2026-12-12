# 职迹 · 个人求职辅助平台

当前交付 **M2：本地岗位发现 → 主简历与 JD 快照 → 有原文引用的岗位差距 → 审阅并另存求职材料**。技术栈为 Vue 3、Spring Boot、MySQL/Flyway、FastAPI 和 LangGraph。业务数据由 Java/MySQL 保存，Python Agent 负责本地岗位搜索和一次性的模型工作流。

这是个人单机工作台，只绑定 `127.0.0.1`，**不搜索招聘网站、不调用博查、不把导入快照当作实时在招**。暂不包含 PDF/DOCX、模拟面试界面、自动投递和求职进度跟踪。

## 快速体验

启动后打开 `http://127.0.0.1:5173/`，点击「导入模拟数据并搜索」。样例公司与岗位均为虚构。页面会显示「全国 Java 后端实习，优先 Spring Boot」的两轮查询和新增匹配；再试「杭州 Java 开发校招」，核对外地岗位和校招渠道未知岗位不会混入严格匹配。收藏一条「待补 JD」岗位，进入「已存岗位」补充任职要求。搜索结果和收藏页都可以取消收藏；如果有补录，确认后会一起删除该条补录，但不会删除原始岗位。

打开「简历中心」导入 [合成 Markdown 简历](samples/m2/resume-demo.md)，也可用「校招通用 / 研发项目 / 实习经历」任一模板新建。可直接点击右侧简历的标题、段落和列表来编辑，也能添加、删除经历条目。切换排版不会改正文，应用修改后再保存版本。不用会 Markdown；如需编辑表格或复杂格式，可展开左侧「高级编辑」。在「已存岗位」选择已补齐 JD 的岗位，点击「打开求职工作台」，选定简历版本后建立工作台。「岗位对照」可逐条或全部对照岗位原文与简历证据，定位旧版本原文，再按需生成简历要点或求职信；预览确认另存才会产生材料记录，编辑材料不会更改主简历。取消收藏不会删除已建立的工作台。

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
