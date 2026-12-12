# 职迹 · 个人求职辅助平台

当前交付 **M1：授权 CSV 导入 → 本地岗位搜索与补搜 → 收藏与补充 JD**。这是单机工作台，只绑定 `127.0.0.1`，未提供公网部署或多人访问能力。**不搜索 BOSS、不调用博查、不把快照当成实时在招。** 简历差距、求职材料、文字面试和复盘尚不在 M1 Web 应用里。

## 快速体验

启动后打开 `http://127.0.0.1:5173/`，点击「导入模拟数据并搜索」。样例公司与岗位均为虚构。页面会显示「全国 Java 后端实习，优先 Spring Boot」的两轮查询和新增匹配；再试「杭州 Java 开发校招」，核对外地岗位和校招渠道未知岗位不会混入严格匹配。收藏一条「待补 JD」岗位，进入「已存岗位」补充任职要求。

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

## 运行验证

```powershell
mvn -f backend/pom.xml test
$python = (Resolve-Path .\.venv\Scripts\python.exe).Path
Push-Location agent
& $python -B -X utf8 -m unittest discover -s tests -v
Pop-Location
npm --prefix web run build
# 三个服务已启动，且使用空白专用测试库时，执行端到端冒烟测试；它会写合成岗位和收藏。
& $python -B -X utf8 scripts/smoke_m1.py
```

[设计](docs/superpowers/specs/2026-12-12-m1-import-job-search-design.md) · [实施计划](docs/superpowers/plans/2026-12-12-m1-implementation.md) · [M0 复盘实验](docs/validation/graph-recovery-results.md)。当前自然语言使用**受限的确定性解析器**支持已验证的 Java 后端/Java 开发、实习/校招、全国/单城市和 Spring Boot 排序偏好。LangGraph 运行实际查询图，但未接大模型开放式解析。真实授权文件及在线自动采集均需另做验收。
