# M3.1 实施计划 · 可续答的文字模拟面试

> **For agentic workers:** implement inline using test-driven-development and verification-before-completion. This is the B04 slice of the approved M3 design; B05/B06 are separate gates.

**Goal:** 在冻结的岗位工作台中创建、退出、恢复一场文字面试；作答先保存、生成失败可重试。

**Architecture:** Java/MySQL 管 session、question、答复 revision；Python Agent 只决定下一题，模型不直接修改业务状态。固定题流程可离线跑；真实模式先预览脱敏数据并授权，不可静默降级。Vue 使用原有岗位工作台扩展页签。

**Spec:** [M3 Harness 设计](../specs/2026-12-13-m3-interview-agent-harness.md)

- [x] 通过 Spring API 测试固定题的创建、保存/跳过、重复提交、错误会话/版本、早结束及历史重开；新增 V5、持久化和 API。
- [x] 测试真实模式同意与本地身份、最近两轮脱敏输入和结构化出题；模型失败不覆盖答复，重试不重复写题；限制主问题和追问状态。模型测试用替身，不发付费请求。
- [x] Vue 面试入口、历史、当前题、回答/跳过/结束和明确的失败/重试界面。浏览器通过隔离 MySQL 跑导入→创建→回答→刷新→恢复→结束。
- [x] 运行 Maven、Python、前端测试/生产构建。记录经验证和未实现事项。不把 B05/B06、跨会话记忆或真实模型质量列为本切片完成项。

完成证据：[M3.1 验收](../../validation/m3-interview-turns-results.md)。本切片未实现 B05/B06 与跨会话记忆。
