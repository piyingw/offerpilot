# M0-B · LangGraph 复盘恢复验证

- **结论：通过 M0 复盘技术验证。** 仅限本机、单运行串行操作、合成输入；未接真实模型、业务库、网络服务或界面。
- **日期与环境**：2026-12-12（北京时间）；Windows、Python 3.12.6、SQLite 3.45.3。`langgraph==1.3.3`、`langgraph-checkpoint==4.3.2`、`langgraph-checkpoint-sqlite==3.2.0`；完整实验依赖见 [requirements.txt](../../spikes/review-recovery/requirements.txt)。
- **验证对象**：[实验源码](../../spikes/review-recovery/review_spike.py) · [跨进程集成测试](../../spikes/review-recovery/test_review_spike.py)。依赖装在临时虚拟环境中，实验数据放临时目录；未初始化 Git 或正式工程。

## 1. 设计和通过口径

`固定合成问答 → 三分支并行（技术 / 表达 / 岗位覆盖）→ 汇总 → interrupt() → 输出确认结果`

- 三个分支必须到达同一个同步屏障才能继续。记录分支开始、成功/失败及汇总，并断言任何分支结束前三个都已开始；不用执行耗时推断并行。
- 首次运行从技术分支观察 SQLite 中表达和岗位覆盖的待合并写入，待两条可读后再注入失败（有超时，不依赖任务完成顺序）。该命令退出后，新进程打开同一数据库和 `thread_id`，以 `invoke(None, ...)` 续跑。断言成功分支不再次执行、其原输出进入报告。
- 汇总后 `interrupt()` 暂停。新进程只读状态不会产生已选任务，普通恢复命令不能跳过确认。用 `Command(resume=...)` 分别验证采纳、修改、跳过。确认产物是检查点中的 `selected_tasks`，不是学习计划数据库记录。

## 2. 实测证据

独立 CLI 手工验收使用 `thread_id=m0-evidence`；PID 为当时进程号：

| 步骤 | PID | 实测输出 |
| --- | ---: | --- |
| `start --inject-failure` | 23648 | `injected_failure`；三个 `branch_start` 先发生；故障日志确认注入前两路成功结果 `coverage, expression` 已写入。 |
| `inspect` | 42904 | 新进程仍读到 `recoverable` 和 `coverage, expression`。 |
| `recover` | 22816 | 仅重跑 `technical`，汇总一次；报告含三个分支结果，返回 `awaiting_confirmation`。 |
| `inspect` | 27612 | 新进程仍为 `awaiting_confirmation`，有任务建议，无 `selected_tasks`。 |
| `confirm edit '做一次 EXPLAIN 练习'` | 15064 | `complete`，仅返回修改后的任务，证据指向合成回答 `answer-1`。 |
| `inspect` | 14988 | 新进程仍能读到 `complete` 和相同确认结果。 |

**执行次数：技术 2、表达 1、岗位覆盖 1；汇总 1 次。** 三个集成测试均通过，覆盖了并行及故障恢复、重启后的采纳/修改/跳过，以及普通恢复不可绕过确认。测试先因 CLI 尚未实现而失败，再用真实 CLI 和 SQLite 检查点验证通过。独立审查指出，若只靠同步屏障，失败可早于另两路写入；为故障注入前的持久化证据补回归测试，先失败、加固后通过。

## 3. 如何复现

在项目根目录 PowerShell 执行（只在系统临时目录创建虚拟环境和实验数据）：

```powershell
$venv = Join-Path $env:TEMP ('career-m0-venv-' + [guid]::NewGuid().ToString('N'))
python -m venv $venv
$py = Join-Path $venv 'Scripts\python.exe'
& $py -m pip install -r 'spikes/review-recovery/requirements.txt'
& $py -m pip check
& $py -B -X utf8 -m unittest discover -s 'spikes/review-recovery' -v
```

手工演示（每条 `python` 命令启动独立进程）：

```powershell
$work = Join-Path $env:TEMP ('career-review-' + [guid]::NewGuid().ToString('N'))
$cli = 'spikes/review-recovery/review_spike.py'
& $py -B -X utf8 $cli --dir $work --thread demo start --inject-failure
& $py -B -X utf8 $cli --dir $work --thread demo inspect
& $py -B -X utf8 $cli --dir $work --thread demo recover
& $py -B -X utf8 $cli --dir $work --thread demo inspect
& $py -B -X utf8 $cli --dir $work --thread demo confirm edit '做一次 EXPLAIN 练习'
& $py -B -X utf8 $cli --dir $work --thread demo inspect
Get-Content -LiteralPath (Join-Path $work 'events.jsonl') -Encoding utf8
```

## 4. 选型与限制

- **SQLite `SqliteSaver` 可用于单机开发、演示的候选。** 若正式版本要多进程或远程部署，应复评检查点后端，并验证同一线程串行调度、并发审批、锁竞争、迁移/备份和数据保留。本轮不锁定生产选型。
- **恢复前提是结果已持久化。** 本实验验证故障后有控制地退出和再次启动，使用同步持久化；不覆盖强制杀进程、断电、磁盘故障或外部模型调用恰好一次。审批节点恢复时从节点开头执行，`interrupt()` 前不应放不可重复的副作用。
- **M3 仍须验证业务写入和权限。** 检查点不是业务事务；需要另测数据库写成功但应答超时后再试、重复确认、跨账号隔离。不能用 M0 小样代替产品集成验收。

依据：[检查点与 pending writes](https://docs.langchain.com/oss/python/langgraph/checkpointers) · [中断与恢复](https://docs.langchain.com/oss/python/langgraph/interrupts)。
