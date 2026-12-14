# 账号面试运行接口（前后端契约）

- `POST /api/interview-previews {mode,savedId?,versionId?,batchId?,resumeVersionId,responsibilities?,requirements?}` → `{previewToken,expiresAt,disclosure,workbench,focusOptions}`。`workbench` 为冻结上下文 `WorkbenchStore.Detail`；`disclosure` 为已有 M2Inputs，固定题为 null。`focusOptions` 只含同一人、同一份上下文已确认的复练任务。
- `POST /api/interviews {previewToken,requestKey,allowProvider,allowJobDisclosure,focus?:{reviewId,suggestionId}}` → 201 完整 Session。`requestKey` 建议 UUID；重试同一次命令需携同 requestKey 和相同参数。
- `GET /api/interviews?bucket=all|active|finished` → 列表；`GET /api/interviews/{id}` → 原 Session 扁平字段，附 `workbench` 和 `draft`（当前题草稿字符串，无草稿为 `''`）。`PUT /api/interviews/{id}/draft {expectedRevision,number,answer}` → 与详情相同；使用返回的新 revision 防止并发覆盖。
- `POST /api/interviews/{id}/next|answers|answer-disclosure|finish` 输入沿用旧对应端点（例如 next/finish 用 expectedRevision，answers 使用 number、requestKey、answer、skip、allowAnswerDisclosure、expectedRevision）；除 answer-disclosure 返回 `{text}`，其余返回完整详情。
- `GET/POST /api/interviews/{id}/review`、`GET .../review/disclosure`、`POST .../review/retry|decision` 与原复盘输入和输出一致。本人场次无复盘 GET 为 204；未登录为 401，跨账号或不存在为 404。所有写请求使用 JSON 和 `X-Career-Local: 1`。不暴露可直接调用 Agent 的运行标识接口。

`GET /api/interviews/{id}/context` 和 `GET /api/interviews/{id}/draft` 也可分别获取完整冻结上下文与 `{answer,revision}`；一般读取单次详情即可。创建预览不代表已开始面试，不写面试场次。草稿保存会推进 revision，尚未提交的草稿从不进入出题或复盘上下文。账号模式仍屏蔽旧工作台 URL。启动器默认运行复盘队列（可显式设置 `CAREER_REVIEW_WORKER=false` 禁用）；离线复盘也需要配套本地 Python Agent，但不会调用 DeepSeek。
