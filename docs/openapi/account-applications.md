# 账号版个人投递记录 · M4 C02

前端组件 `ApplicationTracker.vue` 接收 `request(path,opts)`。全部操作必须由用户明确发起，不调用招聘网站、SMTP 或模型。账号由会话确定。

| 方法 | 路由 | 用途 |
|---|---|---|
| GET / POST | `/api/account/applications` | 当前用户列表 / 手动新建 |
| GET | `/api/account/applications/material-options` | 可关联的本人已保存求职材料 |
| GET / PUT / DELETE | `/api/account/applications/{id}` | 包含时间线、冻结材料正文的详情 / 修改内容 / 删除 |
| POST | `/api/account/applications/{id}/stage` | 显式变更状态并写入时间线 |

白名单：`/api/account/applications(?:/material-options|/[1-9][0-9]*(?:/stage)?)?`。

创建 `company,title,savedJobId?,materialId?,note?,followUpOn?`，默认 `preparing`；关联的是本人真实岗位收藏（排除模拟样例），或手填真实公司岗位。状态：`preparing/applied/assessment/interview/offer/rejected/closed`；变更 `{revision,stage,note?}`。更新 `{revision,company,title,note?,followUpOn?,materialAction?,materialId?}`，材料操作可为 `keep/replace/remove`，默认保留。删除 `DELETE ?revision=当前版本号`。成功响应包含 `id,company,title,stage,revision,followUpOn`；详情为 `{application,history,materialText}`。两个会话并行编辑时旧版本报 409。
