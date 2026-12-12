# M1 授权岗位导入与 Agent 检索实施计划

> **For agentic workers:** Use `superpowers:executing-plans` for inline execution. Steps use checkbox syntax for tracking; work is limited to M1.

**Goal:** 在单机 Web 页面上完成 CSV 导入、库内检索和同义补搜、收藏及 JD 补录。

**Architecture:** Vue 只访问 Spring Boot；Java 持有 MySQL 表、批次、岗位版本和确定性查询；FastAPI/LangGraph 调用 Java 的固定内部查询工具，不访问数据库或互联网。以确定性意图解析器交付可复现验收，真实模型留作后续独立验证。

**Tech stack:** Java 21 / Spring Boot 3.5 / MySQL 8, Python 3.12 / FastAPI / LangGraph, Vue 3 / Vite。

**Spec:** [M1 详细设计](../specs/2026-12-12-m1-import-job-search-design.md) · [PRD v0.2](../../PRD.md)。

## 固定边界

UTF-8 CSV，2 MiB / 1,000 行；授权数据和模拟数据隔离；充足为至少 3 条严格匹配，不足最多补搜一次；不放宽城市、岗位性质、职业证据，不联网检索。运行在本地环回地址；不上传真实数据到外部服务。存储以数据库迁移建立，不覆盖上阶段实验。

## Review Focus

- CSV 中途错误不应留下半批；同日冲突、旧快照或相同内容重放须区分。
- 公司地址或名字里的城市不能满足工作城市条件；全职不是校招。
- HTML 文本/非 HTTP 链接不作为可执行内容，空期不代表在招。
- 补搜失败保留首轮；模拟和授权数据不混用；无数据与查询故障不显示为同一状态。
- 更新岗位或补 JD 后，已收藏版本及原始 JD 保持可追溯。

## 任务与验证

### 1. CSV → MySQL 版本化岗位

**Files:** `backend/pom.xml`、`backend/src/main/resources/db/migration/V1__jobs.sql`、`career.jobs/JobImporter.java`、`career.jobs/JobStore.java`、`JobFlowTest.java`。

- [x] 为 `JobImporter.read(byte[])` 和 `JobStore.importBatch(ImportMetadata, byte[])` 加失败用例：UTF-8 BOM、整批拒绝、幂等重导、模拟隔离、同日冲突和旧批次拒绝。
- [x] 实现导入、事务和 `/api/imports` multipart，返回批次和逐行校验错误；无权使用的真实数据由操作者在本地导入前确认授权。
- [x] `mvn -f backend/pom.xml test`；以 H2 契约测试覆盖逻辑，最终用独立 MySQL 实例做集成验证。

### 2. MySQL 查询工具 → LangGraph

**Files:** `career.jobs/JobSearch.java`、`agent/career_agent/workflow.py`、`agent/career_agent/main.py`、`agent/tests/test_workflow.py`。

- [x] 为 `/internal/jobs/query` 验证城市、岗位性质、证据、过期、JD 完整度、本地数据隔离。契约字段为 `{kind,city,nature,terms,preferSpringBoot}`，返回 `{available,strict,pending,batches}`；岗位键是不可变版本标识。
- [x] 为 `run_search(query, kind, tool)` 验证首轮不足补一次、硬条件不变、合并去重、无数据、部分失败和完全失败；实现图及 `POST /search`。
- [x] Java `/api/search` 代理到 Python 运行，Python 只调用 Java 固定工具路径；不把数据源或请求目标交给模型决定。CLI `python -m unittest discover -s agent/tests -v`。

### 3. 收藏/JD → Vue Web 闭环

**Files:** `career.jobs/JobStore.java`、`career.jobs/JobController.java`、`web/src/App.vue`、`web/src/style.css`、`samples/jobs-demo.csv`、`README.md`。

- [x] `POST /api/saved {versionId,batchId}` 保留旧快照；`PUT /api/saved/{id}/jd` 保存用户补录（与原文分开）；`GET /api/saved` 返回收藏及 JD 状态。测试重复收藏及资料更新不覆盖原文。
- [x] 页面支持导入、检索解释、严格和待核实结果、原链接及收藏、原文与补录；加入示例 CSV 和无凭证启动说明。
- [x] `npm --prefix web ci`、`npm --prefix web run build`；实际通过 Vue 代理或 HTTP 验证「模拟 CSV → 搜索两轮 → 收藏/补 JD」以及杭州冲突负例。文档标明独立 MySQL 验证、未验证真实数据和大模型的范围。

### 4. 收藏取消与 M1 CRUD 补验

- [x] 补齐 `DELETE /api/saved/{id}`，重复请求返回 `204`；只删除选中的收藏及其补录，不改岗位、版本、导入批次或同岗位其他快照的收藏。
- [x] 搜索卡片和「已存岗位」都可取消。收藏有 JD 补录时，先提示会删除补录；拒绝确认或接口失败时仍保留收藏。取消后可以重新收藏。
- [x] 走通「收藏 → 补录 → 取消/确认 → 刷新 → 重新搜索与收藏」，补接口回归和 MySQL 冒烟验证。岗位库不做直接删改；新版从 CSV 导入。用户补录可清空保存，不影响原始 JD。

完整的对象边界与未覆盖项见 [M1 增删改查复核](../../validation/m1-crud-review.md)。

## 验收记录

见 [M1 本地验收](../../validation/m1-local-acceptance.md)。真实授权文件和真实模型尚待各自实测；没有把它们或外部接入勾为通过。
