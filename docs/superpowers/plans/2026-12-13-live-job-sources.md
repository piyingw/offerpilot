# OfferPilot 岗位数据源实施计划

> **For agentic workers:** use Superpowers writing-plans and verification-before-completion; advance by the verifiable steps below.

**Goal:** 找到无需手动逐条整理、可重复获取的真实岗位数据，优先中国大陆 Java 后端实习和杭州 Java 校招。给出能直接查看和重跑的真实结果，不拿几十条固定样本当正式供给。

**Architecture:** 外部源先走独立的只读来源验证及本地索引；记录来源、取得时间、范围和用途。只有许可、字段与生命周期符合现有产品契约的来源才转换为 M1 授权 CSV / 正式接入。许可未确认的来源仅作链接发现和定向复核。远程工作单独统计，绝不补进中国大陆岗位口径。

**Tech Stack:** Python 3.12、HTTPS JSON / SQLite 只读、CSV、静态 HTML；复用现有 Spring Boot 的 M1 CSV 契约，不改变 Java、Vue 或 MySQL 生产运行。

**Spec:** [PRD](../../PRD.md)、[M0 来源验证](../../validation/job-source-results.md)、本轮用户批准先做真实来源再做 M3。

## Global Constraints

- 公开可查看不等于允许二次保存、分发或送交模型；产品化分别审核这三个用途，不把抓取代码的开源许可当作数据许可。
- 仅使用公开文档的只读接口、作者有意发布的查询索引或官网公开页面；不登录代操作、不绕访问限制、不保存联系人。原始第三方数据和导出不提交 Git。
- 先保留原发链接；无法核对工作地/岗位类型保留待核实。不将职位 ID 列表回包、来源发布日期或 HTTP 200 当作在招和 JD 完整证据。
- 试验不动正在运行的预览库、不调用 DeepSeek、不购买 API、不自动投递。没有用户明确安排的后台调度。

## Review Focus

- 空源、限流、权限不明、出口网络故障与真实零命中分开；失败不能覆盖既有结果。
- `Full-time` 与 `Intern` 字段冲突时，区分工作制和实习性质；远程可面向中国与工作地在中国不等价。
- 一个原始岗位多城市/多个索引只计一次；Java 与 JavaScript 分开；校招不能由 entry-level 或应届友好臆断。
- 过期/采集陈旧/未核实的职位不得报实时在招。JD 是否有职责和要求是独立于文本是否非空的证据。

## Tasks and Gates

- [x] **S0 对照与登记。** 阅读 `job_radar`、`JobSpy` 的原仓库；比较聚合、公司连接器、源失败隔离。登记企业 ATS、公共就业/数据和聚合渠道的官方获取办法、许可边界、输入和退出条件。
- [x] **S1 真实取数与覆盖。** 取可读渠道的实际响应/发布资产。做页数或数据量可控的全页分页，不用固定 10–20 条替代数据供给。按源报请求状态、记录数、结构地点、职位性质、重复、日期、可读 JD；远程、中国大陆、杭州分开。两条目标查询单列机筛与人工复核结果；至少检查若干原发详情、反例和关闭/过期的处理。数据只留 `.job-sources/`。
- [x] **S2 可重跑交付。** 在 `scripts/job_source_probe.py` 和 `scripts/tests/test_job_source_probe.py` 提供低频连接、过滤、状态、链接导出回归；输出 `.job-sources/<run>/` 的可点击结果和机器统计。`docs/validation/live-job-sources-results.md` 记录实际结果与重跑方法。目录按源和采集时间标注，避免下一次空响应覆盖这次。
- [ ] **S3 接入门槛。** 优先争取至少两个能够实际读取的独立来源，国内有效供给目标 100+ 去重候选、至少 3 个城市、全国 Java 后端实习 10+ 与杭州 Java 校招 5+ 可复核；是目标，不是凭空承诺。核对许可、衰减/下架、冷启动和 M1 导入后再建立正式定期源。达不到时给出可用层级、实际缺口和扩展路径；不把线索标作可送模型的正式 JD。

执行记录：[实测情况](../../validation/live-job-sources-results.md) · [正向和异常测试](../../validation/live-job-sources-tests.md)。已完成到可重跑的本地只读线索；S3 的产品化许可、下架和 M1 导入不视为通过。
