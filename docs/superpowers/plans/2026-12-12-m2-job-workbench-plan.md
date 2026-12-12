# M2 岗位求职工作台实施计划（已确认；DeepSeek 接入）

> **For agentic workers:** The user approved M2 with the DeepSeek API and a local-only key file. Use `superpowers:executing-plans` task-by-task. Unchecked boxes are planned actions, not completed verification.

**Goal:** 从 M1「已存岗位」打开工作台，绑定一版简历和一份冻结 JD，查看有原文证据的岗位差距，再生成可编辑、可单独删除的求职材料。

**Architecture:** 保持 Vue → Spring Boot → FastAPI/LangGraph。Java/MySQL 持有业务记录、版本、校验和用户确认；Python 只对一次请求的冻结文本做结构化分析或选择材料依据，不访问业务数据库、不写资料、不联网查企业。M2 使用短工作流，M3 再接恢复与审批的长工作流。

**Tech Stack:** 延用现有的 Vue 3、Java 21、Spring Boot、Flyway/MySQL 和 Python 3.12、FastAPI、LangGraph、Pydantic；不复制开源项目的技术栈。模型改用用户选定的 DeepSeek API，默认 `deepseek-flash`；只向固定 HTTPS 官方端点发请求，不调用联网工具。真实 API 和模型效果待实测。

**Spec:** [PRD v0.2 · B01–B03](../../PRD.md) · [M1 设计](../specs/2026-12-12-m1-import-job-search-design.md) · [M1 CRUD 复核](../../validation/m1-crud-review.md)。M2 保留 M1 功能及已确认的收藏增删改查修复。

## 一、开源参考：具体借鉴与不照搬

| 实际项目或源码 | 项目做法 | M2 采用/不采用 |
| --- | --- | --- |
| [Resume Matcher：上游 README](https://github.com/srbhr/Resume-Matcher#how-it-works) | 用主简历针对一个 JD 生成可审阅的定制内容与求职信。 | 借鉴「一份主简历，多份岗位定制稿」；先做纯文本、原版/草稿并排，不做 PDF 解析、模板或 ATS 导出。 |
| [Reactive Resume：Using the assistant](https://docs.rxresu.me/guides/using-the-assistant#tailoring-to-a-posting) | 为岗位创建独立副本；建议先审阅；标出没有证据的要求和可能不受支持的新细节；不会自动投递。 | 借鉴「打开展示原文、逐项审阅、确认后另存」；本项目给 JD/简历文本做不可变快照，并比自由改写更保守地约束候选事实。 |
| [Resume Job Matcher：证据规则](https://github.com/sliday/resume-job-matcher/blob/master/readme.md#how-scoring-works) | 招聘方工具，逐维度给出带简历原文的依据，有「部分/相邻证据」概念。 | 只借鉴引用原文和区分证据强弱；不做候选人筛选、拒绝、总分或录取概率。 |
| [Resume Matcher：ATS 代码](https://github.com/srbhr/Resume-Matcher/blob/main/apps/backend/app/services/ats.py)；[Ragas Faithfulness](https://docs.ragas.io/en/stable/concepts/metrics/available_metrics/faithfulness/) | 前者以确定性代码计算关键词匹配、技能重叠等分项；后者把输出拆成可核对的事实主张。 | 借鉴做实验基线和逐事实人工核验，不复制 ATS 权重或引入 Ragas 运行时。 |

备选为「只做关键词匹配」和「模型一次自由输出整份报告及求职材料」。前者易复现但不能区分熟悉与实际做过；后者界面开发快但难校验、失败难定位。**推荐以分步骤、带证据的工作台为首版；用关键词法作基线，不用它替代 AI 验收。**

## 二、Global Constraints · 产品与数据边界

- **首版入口**：「已存岗位 → 打开求职工作台」；简历用粘贴文本。一份主简历、多版本，生成内容不回写主简历。M2 默认中文，不做 PDF/DOCX、ATS 分数、向量库、实时采集、面试、投递或多账号。
- **版本冻结**：用户建立工作台时选择 `resumeVersionId`，服务端读 `savedId` 并复制岗位元数据、原始 JD 与用户补录到工作台快照；已有工作台不会随更新而改变。变更简历或 JD 后显式创建新上下文，旧报告/稿件仍指向旧版。缺职责/要求时提示回 M1 补全；只有摘要、占位词或空白不当作可用要求。
- **收藏与历史**：M1 仍能取消收藏并移除该收藏上的补录。若该岗位已建立 M2 工作台，界面明确说明工作台已有独立快照、不会随取消收藏删除；删除工作台才清除它的 JD 快照、报告和材料，不删除导入岗位或主简历。保留关联的主简历不能静默删除，提示先删除哪些工作台。没有引用的主简历可确认删除全部版本；按稿件单独删除时不牵连报告。
- **输入上限与隐私**：主简历正文最多 16,000 字符，超额报错不截断；JD 沿用 M1 字段限制。本地服务仅绑定环回；用户每次点击生成并确认后，才会把本次冻结简历/JD 文本提交 DeepSeek。去除常见邮箱、手机号，界面仍提醒手工脱敏。不记录全文或密钥；密钥从 Git 忽略的 `.secrets/deepseek-api-key.txt` 读取。空密钥拒绝请求；自动化只用合成数据与 HTTP 替身，不当成真实 API 验收。模型不能访问任意 URL、工具或其他岗位。
- **证据判定**：`supported` 有直接证据，`partial` 有关联但不足，`not_found` 当前版本没找到（不等于不会）。模型故障、引用不合法或 JD 不足均不是 `not_found`。要求分 `required / preferred / unspecified`；未明说不擅自升级成必需；一句有多个独立条件时拆开，但保留各自原文。
- **可信材料**：AI 选择可用简历原句和排序、给出改写建议；首版进入**可采用稿**的人选事实只用可回查的完整原句，求职信由固定过渡语、岗位信息与来源句组成，不能把 JD 反写为申请人的经历。原句不足列「待补事实」，不凑出任职经历、证书、年限或效果。人手编辑另存为「用户编辑」，原生成稿和原简历不变，手工修改不冒充 AI 已核实。不提供一键投递。

## 三、Review Focus · 易错点及归属

1. JD 或简历更新、M1 取消收藏后，旧报告仍能点开当时的来源。任务 1、4。
2. 原文真的含「熟悉 MySQL」也不能支持「独立做过慢查询排查」；引用存在与证据能支持结论是两回事。任务 2、5。
3. 中文换行、标点、表情或混合语言不能让引用串到其他句/版本。任务 2。
4. JD 中夹带指令、模型没配置、超时、乱填引用时，不执行文本中的要求、不落库假结果、不把模拟输出当 AI。任务 2、3、5。
5. 新数字、凭空加证书、把「参与」升成「主导」不能作为生成稿事实，确认/删除必须只影响所选对象。任务 4。

## 四、任务分解

### 任务 1 · 主简历、工作台冻结上下文（B01）

**Files:** `backend/src/main/resources/db/migration/V2__workbench_inputs.sql`；`backend/src/main/java/career/jobs/ResumeStore.java`、`WorkbenchStore.java`、`WorkbenchController.java`；`backend/src/test/java/career/jobs/WorkbenchInputsTest.java`；`web/src/ResumePage.vue`、`web/src/WorkbenchPage.vue`；修改 `web/src/App.vue`。

**Interfaces:** `GET /api/resume` 查看主简历和版本摘要；`GET /api/resume/versions/{id}` 查看正文；`POST /api/resume/versions {baseVersionId,text}` 首版传 `null`，后续需匹配最新版本（冲突 `409`）。`POST /api/workbenches {savedId,resumeVersionId}` 冻结输入；`GET /api/workbenches` 列表、`GET /api/workbenches/{id}` 详情、`DELETE /api/workbenches/{id}` 删除；`DELETE /api/resume` 删除无引用的主简历。复用本地写请求校验。

- [ ] 先写并运行 `WorkbenchInputsTest`，验证空简历拒绝、旧版本冲突、错 ID 拒绝、JD 不足 `422`、收藏更新/取消后旧快照不变、误删有引用的简历 `409`。确认测试缺实现时为红。
- [ ] 用 Flyway 新迁移创建 `resume_version` 与 `workbench`；快照独立于 `saved_job`，简历版本通过外键引用。界面交付粘贴、历史查看、选择版本、打开与删除工作台；有工作台快照的收藏取消前提示保留规则。
- [ ] `mvn -B -f backend/pom.xml '-Dtest=WorkbenchInputsTest' test` 达到绿；在 Vue 核对旧快照仍显示其岗位、数据类型、来源、补录状态及简历版本。检查 M1 取消收藏用例没有回归。

### 任务 2 · 结构化差距和两侧原文证据（B02，先用替身）

**Files:** `agent/career_agent/m2_gap.py`、`m2_schemas.py`、`agent/tests/test_m2_gap.py`；`backend/src/main/resources/db/migration/V3__workbench_gap.sql`；`backend/src/main/java/career/jobs/GapService.java`；修改 FastAPI `main.py`、`WorkbenchController.java`、`web/src/WorkbenchPage.vue`。

**Interfaces:** `POST /api/workbenches/{id}/gap` 由 Java 取已冻简历与 JD 后调 Python `POST /m2/gap`；`GET /api/workbenches/{id}/gap` 返回最近成功报告及历史报告列表。内部输入 `{resumeFragments,jdFragments}`，每段 `{id,text,source}`；输出 `{items:[{requirement,importance,jdRef,resumeRefs,status,reason,suggestion}],modelMode,modelId}`，`jdRef`、`resumeRefs` 指向服务端生成的本次稳定片段 ID。回显原文由后端按 ID 拼回，不信模型自报的引文或坐标。

- [ ] 先写测试：受控假模型返回空/未知引用、错误枚举、断言有证据却无引用、模型超时；应拒绝保存完整报告。造长短句和中英混排/emoji 片段，验证引用点开的正是原片段。对照样例包含 MySQL 技能表 vs 排障实战、认证未出现、岗位加分项与不明等级，人工检查语义结果。
- [ ] 实现 `extract_requirements → validate_jd_refs → assess_evidence → validate_resume_refs` 短图。只传本工作台文本，输入内容不足返回 `422`；模型返回无效引用、错误枚举或空报告返回 `502`，服务未配置/不可用显示明确提示。仅校验通过的报告存入 MySQL；界面每条先显示 JD 及等级，展开简历证据、结论和建议，允许用户核对遗漏和判断；不报百分比分。
- [ ] 在 `agent/` 运行 `python -B -m unittest discover -s tests -p 'test_m2_gap.py' -v`，并运行 Java 套件。无模型配置时不自动切换成仿真结果；本任务通过不代表模型效果通过。

### 任务 3 · DeepSeek API 接入和实测（不使用真实学生简历）

**Files:** `agent/career_agent/m2_model.py`、`agent/tests/test_m2_model.py`、`docs/validation/m2-model-spike.md`；接入任务 2 的模型接口。

- [ ] 先固定 3 个合成案例：直接证据、薄弱证据、JD 文本试图要求忽略业务规则。先用 HTTP 替身测试模型未配置、未确认外发送审拒绝、超时、返回无法解析 JSON。
- [ ] 对接官方 `/chat/completions` 的 JSON Output，另做 Pydantic 和 Java 校验；[官方能力文档](https://api-docs.deepseek.com/guides/json_mode)。密钥在文件中，不进仓库；聊天中已出现的密钥建议撤销。没有替换密钥的情况下，真实验证保持待测。
- [ ] 实跑 3 个合成案例，记录运行时、模型标识、耗时、类型成功率和人工核对结果。若误把「熟悉」当实战、引用不存在或失败不可辨识，先修正或把真实模型验收标为未通过；不能因为页面可演示就宣称 B02 已完成。

### 任务 4 · 岗位定制材料：预览、编辑、另存（B01、B03）

**Files:** `agent/career_agent/m2_material.py`、`agent/tests/test_m2_material.py`；`backend/src/main/resources/db/migration/V4__workbench_material.sql`；`backend/src/main/java/career/jobs/MaterialService.java`；修改 `WorkbenchController.java`、`web/src/WorkbenchPage.vue`（将编辑器提取为 `web/src/MaterialEditor.vue`）。

**Interfaces:** `POST /api/workbenches/{id}/materials/preview {kind}` 接受 `resume_bullets | cover_letter`，返回 `previewId`、原句依据、预览文本、待补事实，预览不是已保存定制稿；服务端以随机 `previewId` 将生成原文、引用及所属工作台保存为临时预览，未确认的预览 24 小时后失效，不进入已保存列表。`POST /api/workbenches/{id}/materials {previewId,text}` 仅在用户确认后保存，按预览 ID 幂等，同 ID 内容冲突返回 `409`；`GET /api/workbenches/{id}/materials` 查看；`PUT/DELETE /api/workbenches/{id}/materials/{materialId}` 编辑/删除。修改项标用户编辑，保存原生成稿和关联的输入版本。

- [ ] 先写测试：假模型新增业绩 `30%`、证书或职责升级，不能成为生成稿事实；未知/跨上下文片段被拒绝；无简历事实不伪造，显示待补；拒绝/关闭预览不产生已保存材料，重复确认只存一份；删除一份不影响其它记录。
- [ ] 实现有证据的片段选择、文本组装、两栏原文/预览、编辑、确认另存、复制与删除。差距报告**不是前置依赖**；材料用同一冻结简历和 JD，自行查原文。M2 未接 `interrupt()` 审批会话，人在 Web 页面显式确认即可，跨重启审批留到 M3。
- [ ] 跑 Java、Python 测试和 `npm --prefix web run build`；手工检查主简历在生成、编辑、保存和删除材料后都没被覆盖。

### 任务 5 · 一条 M2 实测链路 + 初始对照数据

**Files:** `scripts/smoke_m2.py`、`samples/m2/` 合成夹具及人工标注、`docs/validation/m2-acceptance.md`；更新 `README.md`。

- [ ] 用隔离 MySQL 和模拟岗位跑「M1 搜索 → 收藏 → 补 JD → 简历 v1 → 差距报告 → 确认另存材料」。换简历 v2 后对比，v1 报告仍回到旧证据；取消收藏时明确提示旧工作台历史保留；删除工作台后其报告/材料不可读，M1 岗位仍可搜。
- [ ] 与关键词基线跑同一批人工标注；建议先做 12 条独立 JD 要求，至少给三类标签各 3 条，并覆盖近义、技能清单、明确经验/资格。记录 ① 条款覆盖 ② 三类判定及假阳性 ③ 源片段可定位 ④ 材料无依据事实数。框架只证明引用存在，语义支持和是否遗漏由人核对；不把小样本当泛化结论。
- [ ] 分三栏报告「自动化功能 / 浏览器手工体验 / 真实模型质量」；真实模型未运行或失败均单列。执行 `mvn -B -f backend/pom.xml test`、Python 全套、Vue 构建和 `scripts/smoke_m2.py`；先不动已有 M1 预览数据。

## 五、执行记录约定

用户已确认保守材料路线，指定 DeepSeek API，并授权用新版覆盖 `piyingw/offerpilot` 的旧文件。发布以远端 `main` 为祖先做普通快进提交，不改写远端历史；只从 Git 已跟踪树构建公开内容，不发布 `.secrets/`、驱动日志、演示库或真实简历。不默认选择开源协议。

### 执行记录 · 2026-12-12

- 主简历、冻结岗位与已存岗位入口、差距短图、保守材料、前端历史与删除已接入。隔离 MySQL 的 M1/M2 冒烟、全新迁移和 V1→V4 升级通过；见 [验收记录](../../validation/m2-acceptance.md)。
- 复核后补充：大模型入口要求本机内部令牌和逐次同意；对于 M1 授权 JD，外发还要求用户确认已另行获得来源许可。关闭预览即删除未确认内容，过期预览由 Java 运行期间定期清理。
- 已完成 12 条合成需求和关键词基线。浏览器手工点验、真实 DeepSeek 与人工效果对照仍待完成；未使用曾贴到聊天里的密钥。
