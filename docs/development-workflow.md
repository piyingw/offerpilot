# 个人开发流程 · Skill 调研与建议

**状态：建议稿。** 不安装工具、不创建自定义 Skill，也不在未经确认时修改项目指令。

## 建议：先用已安装的 Superpowers

本机已检查下列四个 `SKILL.md` 都存在。不必再装一套流程框架。

| 阶段 | Skill | 本项目的最小产物 |
| --- | --- | --- |
| 要做什么 | `brainstorming` | 对齐场景、验收和非目标。外部接口先做可丢弃的验证，交付文档不等于获准写正式功能。 |
| 怎么做 | `writing-plans` | PRD 确认后，把一个可演示的用户场景拆成小任务；先写接口和验证方法，不一次性规划完所有模块。 |
| 写核心逻辑 | `test-driven-development` | 优先覆盖失败和边界：跨域链接、空结果 vs 来源故障、岗位过期、复盘重试和重复确认。以可控的替身测试，不拿付费 API 或模型输出做日常测试的唯一依据。 |
| 交付前 | `verification-before-completion` | 运行新鲜的测试和验收场景；记录实测、跳过及阻塞。外部来源或模型尚未实测时，不用模拟数据冒充通过。 |

**固定规则和操作流程分开。** 确认流程后，可以在仓库根目录用短 `AGENTS.md` 约定文档位置、测试命令、密钥不得提交、真实外部验证需要单独记录等常驻规则；何时讨论、规划、测试和验收继续交给 Skill。出现需要让 AI 按固定步骤反复执行的本项目特有任务，再考虑编写项目 Skill。

## 备选：OpenSpec

提供提案、设计、需求差异、任务和归档，适合后期需要管理多项持续变化的需求。当前是单人毕设、项目初建，已有 PRD 和阶段验证记录；暂不叠加 OpenSpec 的目录及命令。两者不是必须同时安装的搭配。

**上游资料**：[Superpowers](https://github.com/obra/superpowers) · [OpenSpec](https://github.com/Fission-AI/OpenSpec) · [Codex `AGENTS.md` 文档](https://developers.openai.com/codex/guides/agents-md)
