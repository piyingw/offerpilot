# 账号与面试中心：页面—接口对照（评审稿）

范围：`auth.html`、`index.html` 的静态演示及其正式实现约定。**以下「新增」未实现；「改造」表示已有能力，但现状不能用于多账号上线。** 页面展示的示例列表、示例反馈和标签不是服务端事实。正式版不从 URL、浏览器存储或前端传入的 userId 判定归属。

| 页面动作 | 正式版接口提案（均以 `/api` 为前缀） | 现状与约定 |
|---|---|---|
| 注册、忘记密码 | `POST /auth/challenges`、`POST /auth/register`、`POST /auth/reset-password` | 新增。发码传 email、purpose；统一受理提示和限流。注册/重置传 challengeId、code、password；按用途消费一次。演示码不能进入正式配置。重置成功撤销旧会话。 |
| 登录、打开个人中心、退出 | `POST /auth/login`、`GET /me`、`PATCH /me/profile`、`POST /auth/logout` | 新增。会话 Cookie + CSRF；资料仅昵称、目标岗位、意向城市等白名单字段可改。邮箱只读。退出清理个人页面缓存。 |
| 面试首页：继续、历史 | `GET /interviews?bucket=active` 或 `bucket=finished`；`GET /interviews/{id}` | 新增账号级入口；现有列表按工作台过滤。返回本人场次 ID、岗位标题、简历版本标签、面试状态、复盘状态；无记录显示空态。正式版新建不会覆盖其他进行中的面试。 |
| 选岗：搜索、收藏、私补 JD | `POST /search`、`GET /saved`；收藏管理 `POST /saved`、`PUT /saved/{id}/jd`、`DELETE /saved/{id}` | 改造。公共搜索已有 `query,kind`；收藏写入已有 `versionId,batchId`。正式收藏查询及增删改限定当前账号。未收藏岗位的临时 JD 随创建场次保存到私人快照，**不调用收藏接口**。 |
| 选择、预览、导入简历 | `GET /resume`、`GET /resume/versions/{id}`、`POST /resume/versions` | 改造为本人范围。已有保存请求为 `baseVersionId,text`；正式版导入后必须取得服务端版本 ID 才能开练，不能拿文件名当 ID。预览和固定版本展示使用同一版本。 |
| 查看开练前外发范围、创建场次 | `POST /interview-previews`、`POST /interviews` | 新增账号级入口。后端核对岗位来源及本人简历，返回用于本次预览的短时 token 和实际允许披露的字段。创建时校验冻结输入和授权；固定题不发模型。前端不再传必填 workbenchId。 |
| 作答、存草稿、返回继续 | `PUT /interviews/{id}/draft`、`GET /interviews/{id}`；`POST /interviews/{id}/next`、`/answers`、`/answer-disclosure`（后二者同一场次前缀） | 草稿新增，仅本人可读，不触发模型；其余适配现有 InterviewController。提交答案保留 `expectedRevision,number,requestKey,answer,skip,allowAnswerDisclosure`。草稿不等于已提交；同步失败不显示「已保存」。 |
| 结束、看报告、确认成长任务 | `POST /interviews/{id}/finish`；同场次 `/review` 下 GET 查状态、POST 发起，`/disclosure` 查外发、`/retry` 重试、`/decision` 确认 | 适配现有 InterviewReviewController。结束面试不等于报告已完成；未开始、处理中、失败、待确认、已完成分别展示。未授权不可自动发起 AI 复盘；最终任务以服务端确认结果为准。 |

**开练示例（目标契约，不是可调用的线上接口）**：`POST /api/interview-previews` 接收 `{versionId:27,batchId:4,resumeVersionId:8,mode:"deepseek"}`；若为不完整 JD 可附本人补充文本。返回 `previewToken, disclosure, expiresAt`。`POST /api/interviews` 接收 `previewToken, requestKey, allowProvider, allowJobDisclosure`，成功 201 返回 `id, mode, state, revision`。固定题模式名沿用 `practice`。重复创建请求不得产生第二场；预览过期或输入变化须重新预览。UI 根据 `needs_question` 请求出题，`awaiting_answer` 展示回答框，`finished` 不再允许写回答。

**兼容边界**：现有 `/api/workbenches/{workbench}/interviews/**` 是旧入口，`X-Career-Local` 不是账号认证。新旧入口必须共用同一鉴权和所有权检查；未完成改造的旧入口必须关闭，不能成为旁路。账号私有响应禁止共享缓存。岗位快照、检查点与归属约束见同目录 `database-design.md`。

**上线门槛（当前未执行）**：冻结上述 DTO、状态码和示例到 OpenAPI，前端类型与测试 fixture 从同一份契约生成。CI 依次验证 Spring 实际序列化/错误响应、前端消费、双账号真实服务浏览器链路。重点断言未登录 401、跨账号资源 404、旧版本并发写 409 后刷新、验证码限流 429、网络失败保留草稿；覆盖普通与旧工作台入口。只有真实后端返回并持久化成功才显示「创建 / 保存 / 确认成功」，不能用静态原型验收代替联调。
