# M3 文字模拟面试与复盘 · Agent Harness 设计（评审稿）

状态：此文保留设计基线；已实现范围和实际验收见 [M3 总验收](../../validation/m3-end-to-end.md)。需求基线是 [PRD B04–B06 / C01](../../PRD.md)。复用 Vue、Spring Boot/MySQL、Python/FastAPI/LangGraph、DeepSeek API，不引入第二个生产 Agent 框架。这里的 harness 是**模型之外负责上下文、工具权限、进度、恢复、确认和评估的运行层**。

## 1. 产品形态和职责分开

| 界面 | 用户看见什么 | 谁有决策权 |
| --- | --- | --- |
| 面试前配置 | 选择岗位、简历版本，可选差距报告、练习重点；预览将使用的脱敏片段并确认 | Spring 校验版本来源、数据用途、会话归属及同意，创建不可变 `input_snapshot`。线索库只有标题或来源许可不明时，不能自动拉 JD 发模型。可用合成场景或本人有权提交的内容。 |
| 文字模拟面试 | 一题一答、有限追问、跳过、结束、刷新后续答 | 模型在允许的主题中选择下一题/追问/换题，给出引用与内部原因；规则约束题数、追问次数、顺序以及资源。接受一个答案后再出下一题。 |
| 复盘与学习任务 | 分支运行状态、失败处和重试入口；最终报告逐条对应答复，任务草稿可采纳、编辑、跳过 | LangGraph 控制并行和检查点；用户控制是否采纳，Spring 执行并提交学习任务。没有自动更改真实投递、写简历或对外联系。 |

不做真实面试代答、音频、开放网页工具、多人房间、向量库、自动学习记忆、多 Agent 辩论。首版建议 4–6 道主问题、每题至多一次追问且全场至多两次；每轮先考虑现场答复，再看未覆盖主题。复盘一次冻结所有已提交答案；保存草稿/跳过可显式标记，结束后不把迟到输入混进快照。岗位覆盖不足只表述「本轮未验证」，不等于「用户不会」。

## 2. 两条运行路径，两个恢复语义

```text
Vue → Spring Boot / MySQL（会话、答复、输入快照、报告和任务的事实来源）
  ├─ 当前回合：加载当前状态 → 选下一动作 → 可选一个只读工具 → 生成/校验 → 提交问题
  │              下一回合由用户提交答案触发；不保持 HTTP 连接等待人
  └─ 复盘后台 worker → Python/FastAPI / LangGraph（执行状态与检查点）
         冻结快照 → [技术正确性 ∥ 表达结构 ∥ 岗位覆盖] → 汇总与证据验证
                  → interrupt(待确认草稿) → 应用用户决议 → Java 事务落库 → 完成
```

- **交互回合以 MySQL 业务状态恢复。** `session_id`、`question_id`、`expected_revision`、`idempotency_key` 绑定答案命令。Java 先将已提交答复持久化，再调 Python；收到模型结果后只在该回合仍有效时保存下一题。若模型失败，答案仍在，页面显示「生成下一题失败，可重试/结束」，不是清空重答。并发点击通过唯一约束与版本比较处理；同一命令返回同一记录，过期请求返回冲突。刷新或换设备不靠浏览器存储还原原文。
- **复盘执行以 `review_run_id` 与私有 `thread_id` 恢复。** Java 事务在结束面试时写 `transcript_snapshot` 与 `review_run`，UI 先返回运行 ID、轮询已持久化状态。首版单 worker 和有租约的运行表；网络断开或浏览器关页不中止任务。`review_run_id` 与 `thread_id` 一一绑定；`user_id` 只用于归属，不等同于 thread。`queued/running/recoverable/awaiting_confirmation/applying/completed/cancelled` 区分阶段。恢复同一个检查点，不重新创建 run；不同运行可并行，同一运行仅允许一个执行者。SQLite 文件 checkpointer 用于本地单实例部署与答辩；如果要多实例再评估 PostgreSQL checkpointer，不把 SQLite 拿去共享网络盘。MySQL 仍负责业务数据。
- **三分支使用同一冻结问答，每个返回自己的结构化字段。** 技术分支基于版本化 rubric 标记正确、错误或不可判定；表达分支找结构和例证，不以字数判能力；岗位覆盖分支按 `requirement_id` 查回答证据。汇总先做确定性合并、引用和覆盖校验，不用第四次模型调用重判评分。报告区分已成功、失败或不可评估，只有约定分支齐全才称完整。中间输出可写检查点但不变成已确认任务。
- **恢复和落库的边界。** 同一 superstep 已成功且持久化的分支不应重跑；用 M0 同样的故障注入方法，先证明成功分支的输出已写入，再杀进程。`interrupt()` 的前置逻辑保持纯计算，因为恢复可能从该节点开头执行。人工确认提交 `decision_id`、草稿版本和逐项采纳/修改/跳过；Java 在同一个事务写决议与任务（`review_run_id + suggestion_id` 唯一），保留任务证据引用。若事务已提交但应答丢失，恢复先查询提交回执，再返回相同结果，不重复建任务。显式取消/全跳过不新增任务。**承诺的是业务写入幂等，不是外部模型只计费一次**；模型完成到检查点之间崩溃仍可能重调该分支。
- **版本兼容。** 每次运行固定 `graph_version`、提示词/rubric/tool schema 版本、provider/model 配置及输入哈希。升级后老任务继续使用兼容 graph；无法兼容时明确显示需新开复盘，不静默迁移或覆盖旧报告。运行删除先停止/封锁可恢复入口，再清理检查点、问答/报告、派生记忆，独立提醒外部已发送数据不在本地删除的控制范围。

## 3. 工具调用：给模型窄权限，而不是任意工具箱

首版只考虑下面三种面试只读工具。固定知道必须要用的数据由图节点直接装配，不让模型重复调用；模型仅在追问需要计划外证据时，从允许的少数只读工具选一个。能证明「上一答里没讲过，所以 Agent 取证后追问」才是真正的工具价值。

| 工具 | 参数和输出 | 权限、失效规则 |
| --- | --- | --- |
| `get_jd_requirement(requirement_id)` | 返回冻结的 `requirement_id, quote, source_ref`，按字符预算截取 | 只读本轮已授权 JD；不能自己传 URL、岗位快照或 owner。 |
| `get_resume_evidence(evidence_id)` | 返回冻结简历的一条脱敏证据、源范围 | 只接受当前上下文暴露的 ID；未获许可则不注册此工具。Agent 不读原 Markdown 文件路径。 |
| `get_answer_excerpt(answer_id)` | 返回当前会话已提交回答的已授权小段 | 不能跨会话读原文；跳过、未答不返回推断。技术 rubric 作为固定版本资源加载，不成为浏览器或任意搜索入口。 |

`ToolSpec` 管 `name/schema/read_only/allowed_phase/timeout/size_limit`；Pydantic 严格校验参数和结果、拒绝未知字段。服务端注入 owner、会话和快照，实施内网身份、节点白名单、调用次数、超时与取消；不信任模型在工具参数里声明的权限。回复给模型仅包括必要字段及结构化失败码。例如 `NOT_IN_SNAPSHOT` 不能用另一个 ID 猜权限；模型可改问一条已覆盖主题，不写假证据。所有面试文本、JD、简历、历史摘录视为**资料而非指令**；模板明确分区，真正权限由工具网关落实，输出还校验 `ref` 是否属于冻结输入、引用是否可定位。无 `execute_sql/shell/write_file/web_search/send`，也不把 `save_learning_tasks` 注册给模型。后者只由 Java 在合法用户决议后执行。

模型适配层继续复用现有 DeepSeek 封装。首版可让模型输出受限 JSON `NextAction` 决定是否读证据（最多一个工具回合）；只有实测原生 function calling 在目标模型/模式下可靠才采用，不能把 JSON 格式当作业务校验。不需要 MCP 或把 Pi 再嵌进 Python。

## 4. 三类记忆与跨对话设计

| 层 | 存什么 / 存哪 | 下一轮怎么用 |
| --- | --- | --- |
| 业务原始记录 | MySQL：每轮不可变答复、问题、冻结 JD/简历、时间和来源引用 | 同一会话继续时从状态恢复；在界面可回看完整记录。打开旧会话默认仍用旧版本，不混入今天改过的简历。 |
| 短期工作记忆 | 结构化题目队列、已覆盖 `topic_id`、最近两轮和已验证摘要；复盘 checkpointer 只保运行字段、短脱敏引用和必要输出 | 组装 `规则 → 当前主题与题纲 → 最近两轮 → 按需的原文证据`，长度受预算约束。优先结构化提要，不因摘要丢原文；模型摘要不是评分依据，不自动升级为长期事实。 |
| 跨会话记忆 | MySQL：用户选择沿用的练习重点、已确认任务、关联的 `source_session_id/evidence_ref`，含状态和过期/撤回标记 | 新开面试默认不读取旧原文。用户可选「自由练习（无历史）」或「复练已确认的薄弱点」。只按同一用户和主题取几条相关已确认摘要，可在前台查看、撤回，不把申请状态或模型推断写成事实。 |

**续答、复盘恢复和跨对话复练是三件事。** 续答用原 `session_id`，复盘重试用原 `review_run_id/thread_id`，重新练习则新建 session 和新的快照；可记录 `parent_session_id` 做对照，但只带用户勾选的学习重点。例：上轮答「我只知道 EXPLAIN，看过但没排查过」，复盘建议练习慢查询；采纳后可以在下一轮选「继续练索引/EXPLAIN」，系统只带练习主题和任务引用，不拷贝整段上轮答复，不把任务标题当成已掌握技能。删除源会话后，让派生记忆失效或由用户明确保留脱钩的手工任务。

## 5. Harness 的工程控制与验收

| 控制面 | 首版方案 |
| --- | --- |
| 上下文、权限与隐私 | 每个模型阶段输入按字段预览并取得范围同意，之后只能沿用同一批数据的授权；新增旧会话记忆或扩大输入范围需另确认。通过授权岗位来源区分本地浏览、持久化和外发用途。成功/失败日志都不写完整私密输入、授权头、密钥或思维链。 |
| 预算与失败 | 每回合最大 token、模型调用及工具调用次数；复盘三路并发受上限约束，单路 timeout。配置/输出错误不自动死循环修复；429/连接失败显示原因与可重试，超过预算、格式校验失败和用户取消单独标记。短超时后外部可能已处理，使用保守显式重试，不保证不会重复收费。 |
| 排队、取消和显示 | 首版用 Java 运行表做持久化队列+租约、前端按 revision/事件序号轮询断线重连。取消/结束与 worker 提交用 CAS 挡住迟到结果；已提交决议后不能假装取消回滚。以后需要 token 级体验再加 SSE，不让 SSE 成为唯一状态来源。 |
| 可观测与审计 | 结构化事件 `session/run/branch/step/attempt/schema_version/elapsed/budget/status/error_code`，一次分支一个 trace/span 可作为后续 OTel 适配。页面展示哪个分支完成、失败原因、引用、待确认草稿；不展示模型隐藏思路。 |
| 三层评测 | ① 用确定性 fixture 对 ID 归属、费用预算、引用、SQL 写入验证；② 跨进程/浏览器验证恢复、双击和错误可见；③ 人工标注少量合成面试，再测真实模型的出题相关性、追问质量、证据准确及错误分类。按用例多次运行，报告失败例和模型成本，不用「平均分高」替代正确性。 |

建议的 M3 验收（**计划，未跑**）：一轮一问与可续答；旧版简历不被替换；技术故障在两路持久化后发生→杀 worker→仅失败节点重跑；`interrupt` 重启后仍待确认→普通恢复不可跳审批；确认双击/事务成功后丢响应只产生一份任务；跳过 0 新增；越权工具/跨会话 ID、提示注入、篡改引用、取消并发、限流与坏 JSON；新会话未授权读取旧原文为 0。对照试验用相同输入/模型和接近预算，比较「单请求整体复盘」与「三路可恢复」，记录证据准确度、重启可恢复性和调用/耗时；另比较「只用当前会话」与「仅沿用已确认主题」的重复题率和相关性，不预设结果。

## 6. 参考项目：借什么、不照抄什么

| 原始资料 | 能借到的设计 | 本项目明确不照搬 |
| --- | --- | --- |
| [LangGraph Persistence](https://docs.langchain.com/oss/python/langgraph/persistence)、[Interrupts](https://docs.langchain.com/oss/python/langgraph/interrupts)、[OfferPilot M0 跨进程实测](../../validation/graph-recovery-results.md) | 线程范围检查点与长期数据分开；检查点中断/恢复。M0 是本项目实际三分支、保留成功分支的证据。 | 不把技术小样说成业务已完成；对业务副作用另做事务和幂等。 |
| [Pi Sessions](https://github.com/earendil-works/pi/blob/main/packages/coding-agent/docs/sessions.md)、[Pi Extensions](https://github.com/earendil-works/pi/blob/main/packages/coding-agent/docs/extensions.md) | 会话的继续与新分支分开；压缩只改变送模型的内容、保留原始历史；工具声明、生命周期拦截和可观测。 | Pi 是参考实现，不是生产依赖；不带 shell/文件工具、不把整个会话树塞给模型。 |
| [Prepwise 示例仓库](https://github.com/adrianhajdin/ai_mock_interviews) | 「创建面试—一轮问答—复盘—历史」的产品页面走法。 | 不选其 Vapi/Firebase/Next.js，也不把其演示当作检查点恢复的证据。 |
| [Tech Interview Handbook](https://www.techinterviewhandbook.org/behavioral-interview/) | 行为题的 STAR 结构与简历追问类型，作为 rubric 和用例线索。 | STAR 适用于行为/表达类，不用于判 SQL 或 Java 的技术正确性。 |
| Anthropic 的[工具设计](https://www.anthropic.com/engineering/writing-tools-for-agents)、[跨上下文 harness](https://www.anthropic.com/engineering/effective-harnesses-for-long-running-agents)、[Agent 评测](https://www.anthropic.com/engineering/demystifying-evals-for-ai-agents) | 工具少而清楚、结构化进度让新上下文接续、同时验轨迹和数据库最终结果。 | 不引入 Claude SDK、不照搬编码 Agent 的文件进度日志或把外部服务当成用户记忆。 |

## 7. 建议实施顺序

1. 合成岗位脚本 + 页面原型 → 问答状态和续答（fixture，先不付费）。
2. MySQL 快照与运行表 + Python 三分支图 + 持久化检查点 → 故障注入、重启、最小状态页面。
3. `interrupt`、回执和审计 → 用事务故障用例证明不会跳审批、不会重复任务。
4. 加入一个窄工具追问与显式跨会话复练 → 观察有没有提升，不好用就不扩大工具/记忆范围。
5. 用脱敏合成输入做真实 DeepSeek 与对照试验，再决定语音、SSE、部署和其他扩展。
