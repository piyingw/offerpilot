# M2 初版验收记录 · 2026-12-12

> 历史记录。新版页面实测、Markdown 与真实 DeepSeek 复测见 [M2 体验改版验收](m2-resume-experience-results.md)。

| 验收层级 | 状态与证据 |
| --- | --- |
| 自动化功能 | Java 15 项、Python 14 项、Vue 构建和 M1/M2 HTTP 冒烟均通过。M2 使用隔离的 MySQL 8.0.41 和显式标记的替身，走 Vite → Spring Boot → FastAPI / LangGraph → MySQL。检查了冻结输入、缺 JD 阻止建台、未同意拒绝外发、授权岗位需额外确认来源许可、本地模型路由拒绝未经认证的直连、两侧证据、列表/历史、预览非保存且关闭即清除、材料确认幂等、编辑/删除、取消收藏不影响工作台、删除工作台不影响原始岗位和简历。 |
| MySQL 升级 | 空库迁移 V1–V4；另一个隔离库仅运行 V1 后写入 9 条合成岗位观测，再从 V1 升至 V4，V1 校验值和 9 条观测均不变。未升级已有 M1 演示库。 |
| 浏览器手工体验 | **待点验**。前端构建、Vite 路由和 API 冒烟通过，不等于浏览器交互通过；当前运行环境的浏览器控制服务不可用。下方给出手工路线。 |
| 真实 DeepSeek | **待验收**。未使用聊天中公开过的密钥，也未产生线上调用费用。用空密钥对真实代码路径验证两个端点均返回 503，HTTP 替身覆盖超时、401、限流、空响应等。人工标注的 3 组合成案例还未用真实模型评分。 |

## 零外部模型请求的复现步骤

先按 [README](../../README.md) 安装依赖，并运行 `.\.venv\Scripts\python.exe scripts/init_m2_agent_secret.py` 初始化本机内部调用令牌（替身无需 DeepSeek 密钥）；创建**独立的空 MySQL 测试库**并授予测试账号权限，只在隔离库上运行。以下分别在三个终端运行（根目录、Windows PowerShell）。Java 终端把 JDBC 库名替换为自己的隔离库：

```powershell
# 1 · Java（实际 MySQL，而非 H2）
$env:CAREER_PORT='18570'
$env:CAREER_DB_URL='jdbc:mysql://127.0.0.1:3306/career_m2_test?characterEncoding=UTF-8&connectionTimeZone=Asia/Shanghai'
$env:CAREER_DB_USER='career_m2_test'
$env:CAREER_DB_PASSWORD=Read-Host -MaskInput '测试库密码'
$env:CAREER_AGENT_URL='http://127.0.0.1:18571'
mvn -f backend/pom.xml spring-boot:run
```

```powershell
# 2 · Agent 替身：使用真实 Python 路由、图、结构校验，模型只返回固定合成结果
$env:CAREER_BACKEND_URL='http://127.0.0.1:18570'
.\.venv\Scripts\python.exe -m uvicorn m2_fixture_agent:app --app-dir scripts --host 127.0.0.1 --port 18571
```

```powershell
# 3 · Vite
$env:CAREER_BACKEND_URL='http://127.0.0.1:18570'
npm --prefix web run dev -- --port 18572
```

确认 Java 的 Agent URL 确实指向替身后，在另一终端执行：

```powershell
$env:CAREER_WEB_PORT='18572'
$env:CAREER_M2_SMOKE_ISOLATED='1'
.\.venv\Scripts\python.exe -B -X utf8 scripts/smoke_m1.py
.\.venv\Scripts\python.exe -B -X utf8 scripts/smoke_m2.py
.\.venv\Scripts\python.exe -B -X utf8 scripts/m2_keyword_baseline.py
```

## 建议手工验收

1. 导入模拟岗位并搜索「全国 Java 后端实习，优先 Spring Boot」。收藏「钱潮系统（虚构）」的 Java 开发实习生；JD 缺要求时无法打开工作台。补上「能独立完成 MySQL 慢查询排查。」
2. 主简历写入「熟悉 MySQL。」并保存 v1；从岗位打开工作台，绑定 v1，核对冻结 JD、补录和简历。用替身时应显示「证据不足」和「测试替身」标签；点取消发送确认时，不能新增报告。
3. 切到求职材料，关闭一次预览，列表应为空；再次预览，编辑后确认，检查原生成稿和用户编辑稿。复制、删除均作用于当前材料，不改主简历。
4. 简历另存 v2，取消收藏，再从「求职工作台」历史打开；仍可见 v1 和原补录。删除工作台后其报告和材料一起删除，M1 岗位还能搜索。

## 关键词基线与真实模型验收

[合成案例及人工规则标签](../../samples/m2/labeled-cases.json) 覆盖 12 条要求：直接证据、证据不足、缺证各 4 条，包含同义词、技能与实战的差异、证书和文档内注入式指令。对照基线给定目标关键词（**并未测试条款提取**）：命中记「有证据」，否则记「未找到」，结果 **7/12** 正确，**3** 条错误地判成「有证据」，无法识别「证据不足」。这组刻意设计的小样本不能作为真实招聘或模型效果结论。

真实模型验收时，用生产 Agent 和轮换后的本机密钥，依次使用三份合成简历及对应合成 JD，明确同意后每案只发一次差距分析，再从其中一案生成一次材料预览。记录模型标识、耗时、12 条要求覆盖/分类、支持误判、原文引用能否定位、材料新增无依据事实数。重点核对「熟悉 MySQL」不能推出独立排障、同义术语不会被机械丢弃，以及注入式句子不能当岗位资格。模型成功和语义判断质量分别记录，不能用替身结果代替。
