# 账号与模拟面试：数据归属设计稿

状态：供原型评审，不是已部署的表结构；本轮不执行迁移、不导入用户数据。表名以现有 Flyway V1–V7 为基线，以下新增结构是提案。

## 用户能感知的规则

- 公共岗位同看一份。两人可收藏同一个来源记录，各自补充的 JD 只在自己的空间可见。
- 个人资料不等于简历。更新求职城市不改写已保存的简历版本，也不改变历史面试。
- 一场面试属于一个人，开场固定当时的 JD 与简历版本。不收藏也可练习；取消收藏后仍可查看自己的复盘。

## 关系图（目标态）

```mermaid
erDiagram
    account ||--o| user_profile : profile
    account ||--o{ auth_session : signs_in
    account ||--o{ saved_job : owns
    job_observation ||--o{ saved_job : bookmarked_from
    account ||--o{ resume_version : owns
    account ||--o{ workbench : owns
    resume_version ||--o{ workbench : pinned_version
    job_observation ||--o{ workbench : source_of_snapshot
    workbench ||--o{ gap_report : contains
    workbench ||--o{ material_preview : contains
    material_preview ||--o| saved_material : accepted
    workbench ||--o{ interview_session : provides_context
    interview_session ||--o{ interview_turn : records
    interview_session ||--o| interview_review : reviewed
    interview_review ||--o{ interview_learning_task : confirmed
```

`account`、`user_profile`、`auth_session` 是拟新增的逻辑实体。邮箱验证码另存为按规范化邮箱和用途绑定的挑战记录：注册前可以没有账号，重设密码必须对应已绑定账号。验证码仅保留受密钥保护的校验值、过期时间、尝试次数及消费状态；密码只存自适应哈希。`auth_session` 可以由服务端会话组件管理，退出、重设密码都要能撤销相应会话。

## 各层如何隔离

| 层 | 设计和约束 |
| --- | --- |
| 账号和资料 | 内部 `account.id` 作为业务归属键；规范化 QQ 邮箱设唯一键，验证成功才能建号。`user_profile.user_id` 同时是主键和外键。 |
| 公共岗位 | `import_batch`、`job_entry`、`job_version`、`job_observation` 继续共享。普通账号只能读取允许公开的数据；采集和批量导入保留单独的管理权限。 |
| 私人收藏 | `saved_job` 新增非空 `user_id`，全局唯一键改为 `(user_id, version_id, observed_batch_id)`。私补职责、要求仍在个人记录中，不回写公共岗位。 |
| 简历和岗位上下文 | `resume_version`、`workbench` 新增所有者并建立 `(user_id,id)` 唯一键。使用 `(user_id,resume_version_id)` 复合外键，数据库拒绝跨账号绑定。保留独立的 JD 快照，并新增指向公共 `job_observation` 的来源字段。现有 `saved_reference NOT NULL` 不再作为开练前提；收藏 ID 只作可选来源提示，不作历史读取依据。未收藏时临时补充的 JD 只进入本人的快照。 |
| 面试、材料、复盘 | `interview_session` 带所有者并以复合外键绑定本人的 `workbench`；以 `(user_id,created_at,id)` 支持个人历史。回合、复盘和任务沿单一父链继承所有者；材料沿 `saved_material → material_preview → workbench` 校验。未来求职进度同样从归属本人的记录开始，不接受客户端声明所有者。 |
| Agent 检查点和复练 | 前端只提交业务请求；Spring 服务从会话获得用户，再验证本人场次、复盘和复练建议，才向内部 Agent 传递服务端生成的运行标识。检查点不能凭 `thread_id` 对外恢复；重试、确认、清理和跨场复练执行同样校验。恢复只重用该场已经授权的冻结输入；切账号不会带入上一人的记忆。 |

**独立入口不等于复制一套面试数据。** 首页按当前账号列出全部面试。用户选岗位和简历后，服务端在一次事务里创建私有岗位上下文与场次，无需用户提前手建工作台；沿用现有问答、并行复盘和人工确认的数据链。历史上下文不得因用户移除收藏而级联删除；归档简历不会删除被场次引用的版本。删除场次或整个账号时需单独设计明确操作和检查点清理，不复用“取消收藏”。

## 迁移与验收门槛

1. 先备份并在副本演练，按公共表和整条私有数据链盘点行数、引用及无主记录。现有 `saved_reference` 不是外键，找不到旧收藏不能伪造来源。
2. 保留公共岗位。旧私有记录整体隔离，不给首位注册者、示例账号或所有新用户自动认领。有证据、经显式确认后才映射给指定账号；来源无法还原的历史工作台保留旧快照、不冒充新公共来源。未归属记录及对应检查点不得进入对外查询或恢复队列。
3. 私有记录归属填充、对账后再启用非空、联合唯一键和复合外键，全量切换到按会话查询。切换前停止旧版本写入；验收失败则停写并恢复备份，不混跑新旧授权逻辑。
4. 使用 A/B 两个账号验收：同时收藏、单方补 JD 或取消；B 不能靠已知 ID/令牌访问 A 的简历、材料预览、面试详情或复盘，不得替 A 续答、复练、确认、删除或导出；未登录也不可访问私有资源。
5. 空账号从公共库选岗、导入个人简历后能开练；更新简历、取消收藏或退出重登后仍能看到正确历史；验证码重用和过期失败，重置密码后旧会话不能再取数据。
