# 真实岗位数据源 · 实测结果（2026-12-13，北京时间）

**结论：个人求职线索已能直接使用；尚无授权明确、可连到公开产品并自动送模型的通用 JD 供应源。** 这次读的是实际接口和开源发布资产，不是模拟 CSV。未写生产预览库，未调用模型、购买套餐或使用账号。索引不是在招证明。

## 可直接用的来源

| 来源 | 读取方法与实测 | 建议用途 |
| --- | --- | --- |
| [job_radar](https://github.com/lijiaqi-AI-Product-Manager/job_radar) / [发布资产](https://github.com/lijiaqi-AI-Product-Manager/job_radar/releases/tag/data-latest) | 取公开 `jobs.db.gz`；校验 GitHub 发布页 SHA-256，解压后只读 SQLite。索引 375,448 行（含历史及重复），309,114 行未标关闭，不等于在招。按近 7 日、未到已知截止日、明确地点和标题 Java、原发 URL 去重，得 26 条实习、7 条杭州校招。 | **主渠道：本地找国内校招/实习，原发页复核。** 代码 MIT 不覆盖整库第三方内容；本轮未下载 JD 库、未二次分发。 |
| [FreeHire 公共 API](https://freehire.me/docs/api) | 两组搜索分别取 3 页 236 行、10 页 934 行；源内去重后 1,125 条。只检索个人使用公开端点，不尝试取得付费接口字段。实习宽筛 217，其中标题明写 Java 5；另有杭州校招宽筛 1。 | **补搜。** 以 FreeHire 详情链接跳转核对；公开 API 文档说明匿名读限个人非商用，给他人提供产品需相应数据许可；免费响应不提供雇主原发链接字段。 |
| [SmartRecruiters Posting API](https://developers.smartrecruiters.com/docs/posting-api) / [博世中国招聘](https://www.bosch.com.cn/careers/) | BoschGroup 中国过滤 14 页 / 1,372 行；Ubisoft2 1 页 / 9 行；Visa 正常空结果。抽验 10 条已发布详情，10 条 `active=true`、职责与任职要求字段均非空。 | **官方详情对照源，不是通用 Java 校招主源。** 本轮企业清单里没有符合两条 Java 目标查询的确认项；可读不等于允许对外重发或送模型。 |
| [北京公共数据开放目录招聘岗位](https://data.beijing.gov.cn/zyml/ajg/srlsbj/466e22a6b0314b4298864dcfb1a50803.htm)、24365 | 前一轮核对了目录/机构对接方式。本轮未取得下载文件或校园接口授权。 | 不计入可用供给，不需要先开账号才能用上述本地线索。 |

参考实现：`job_radar` 的索引与 JD 分库、职位生命周期和 GitHub 快照发布；[JobSpy](https://github.com/speedyapply/JobSpy) 的按站点适配、公共字段归一化以及搜索发现/岗位详情分开。这里只借鉴架构，不使用抓取代码、代理或绕过访问控制；没有接入 BOSS/智联非公开接口。未验证的仓库不当作参考证据。

## 供给、原发页和测试

- 最后一次完整分页：**2026-12-13 03:22:32**；结果 2,539 条（源内去重，可能跨源重复）、2,524 条识别出中国大陆城市，28 个城市。Java 开发实习宽筛 243 条，其中 31 条标题明写 Java；杭州 Java 校招候选 8 条，其中 7 条标题明写 Java。宽筛只是 JD 提过 Java，不代表 Java 后端主岗位。未逐条复核统计；不声称全国全量或在招。
- 选取 JobRadar 7 条杭州校招和 14 条 Java 开发实习候选作官网抽验；用无登录 Chromium 从原发页观察到岗位标题和两类 JD 区块的 **7 条校招 + 10 条实习**，另有 4 条未核实，均未当作通过。典型例：神州信息/新华三的杭州校招、仙工智能 Go/Java 后端实习。出题前仍须检查具体职责及许可，标题不等同于需要纯后端/Java 唯一技术栈。两类区块同时可见也不是正式在招证明。
- [测试用例](live-job-sources-tests.md)：10 项自动化通过。MockTransport 验证第二页 429 保留前页且不重试、503/403/超时/返回 HTML 时其他源继续、重复/空/短页不冒充完整、错 ID 拒绝；SQLite 检查过期、关闭、陈旧数据与链接去重。Edge 验证 2,539 / 31 / 243 / 8 / 0 筛选计数、17 条通过与 4 条未核实的状态、链接属性与渲染时无第三方请求。未对真实源注入故障。

## 本地输出与重跑

打开 `.job-sources/20261213-032232-230760/index.html`，先选「Java 实习 · 标题明写」或「杭州 Java 校招」；`verified-originals.html` 直接看官网抽验；`stats.json` 和 `leads-not-for-import.csv` 用于浏览和统计。原发页核对数据在 `.job-sources/job-radar-evidence/original-rendered-checks.json`。这些目录已被 Git 忽略。**CSV 是求职线索，不是 M1 的授权导入文件。**

```powershell
# 启动项目 Python 环境后，从仓库根目录执行。
python -B -X utf8 -m unittest discover -s scripts/tests -v
python -B -X utf8 scripts/job_source_probe.py
# 可选：从 JobRadar 发布页/官方 CLI 取得本地 jobs.db；不需要运行其采集器。
python -B -X utf8 scripts/job_source_probe.py --job-radar-db .job-sources/job-radar-evidence/jobs.db
```

这次只读库来自 `2026-12-12T14:42:12Z` 公开发布资产，`jobs.db.gz` 89,783,632 字节，校验值 `4e7fc2196c83fb738c865ed39fc9c23d4814873ded699161d179a17bbe0fcea8`。重新下载时以上游对应资产声明的哈希核对，不把这个历史摘要写死为新版校验。CLI 生成带时间的新快照，不覆盖上次输出；官网浏览器抽验是本轮独立证据，不冒充每次重跑自动复核。

## 正式接入门槛

- **候选供给验证通过，产品化许可未过。** 同日多轮验证了可重跑，不是跨日稳定性证明。若要将其接进 OfferPilot，建议先用独立的「真实岗位线索」入口，只给原发链接与采集时间，不伪装「授权 JD」。第三方正文的本地持久化、公开展示和传给 DeepSeek 分别确认；获取明确许可后再设计源级许可字段、下架状态和 M1 导入。
- 初步可用结果留本地，没有把原始第三方数据提交到 Git，也没有动 M3 正式代码。
