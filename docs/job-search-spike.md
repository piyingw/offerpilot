# 岗位搜索 Agent · 可行性验证记录

**日期：2026-12-12（北京时间）**
**结论：公开网页抽样有正例和反例；博查 API 尚未实测，不能定为正式数据源。**

本次目标是验证「限定来源发现链接 → 打开原页 → 判断城市、类型、有效性和 JD 完整度」。没有实现 Agent、批量采集器或网站登录；只做少量只读检查，不保留原始页面或招聘联系人信息。

## 1. 验证方法

- 用公开网页搜索按校招/就业来源做小样本检索，目标为 **Q1 全国 Java 后端实习（Spring Boot 优先）**、**Q2 杭州 Java 开发校招**。检索使用目标关键词和同义词；Q1 不指定城市，Q2 把杭州和校招视为硬条件。
- 人工挑选 6 条正反例，用浏览器检索结果和独立 HTTP GET 对照。先检查是否返回页面，再核对职位正文或初始响应内职位字段。不把 HTTP 200、搜索摘要和索引日期当作在招证明；也不以企业名或网站所在地推断工作地点。
- 这是**人工抽样**，不是博查的结果集、全量命中率、自动抽取准确率或跨日稳定性测试。当前环境未配置 `BOCHA_API_KEY`，未请求需要认证的博查接口，未产生调用费用。

## 2. 实测样本

| 样本 | 公开来源与岗位 | 核查结果 | 产品应如何处理 |
| --- | --- | --- | --- |
| Q1-1 | [四川大学就业指导中心 · 差旅壹号 Java 开发工程师](https://jy.scu.edu.cn/index/index/employjobdetail.html?data=MDAwMDAwMDAwMJG6n3_Ed6imi4qQtLh4Y5WKzra6s3bddricp9CWi5qikaeWacSdqLqGfaK2w4iil5C4zNbGiL-E) | 成都；发布页标记「全职;实习」且有实习说明；有职责、要求和截至 2026-12-31 的发布页有效期。明确的是 Spring Cloud，不能等同明确要求 Spring Boot。 | 可用 JD；保留两种岗位性质，不虚标 Spring Boot，不把发布页有效期当雇主实时库存。 |
| Q1-2 | [国家大学生就业服务平台 · Java 实习生](https://www.ncss.cn/student/jobs/5NNdH4jhdUcoudK7gGgBRU/detail.html) | 武汉；实习；有职责、要求及 Spring Boot，但直接读取的页面正文标记「职位已下线」。 | 不进默认在招结果；可作离线分析的历史样本。 |
| Q1-3 | [合肥工业大学就业网 · 杭州麦宝 Java 后端开发实习生](https://gdjy.hfut.edu.cn/detail/job?id=3223510&menu_id=40265) | 正文模板需渲染，初始 HTML 内嵌职位字段；工作城市实际是合肥，虽然公司名含杭州。页面字段标记招聘中，但要求里的实习时段与平台有效期不能互相代替；未认定职责信息完整。 | 可作全国线索或人工核验；不能作为杭州命中，不能把平台状态当已确认仍招。 |
| Q1-4 | [百度校园招聘 · 实习岗位详情链接](https://talent.baidu.com/jobs/detail/INTERN/a3431f5a-582d-4829-899b-a70a2882604a) | GET 返回 200，但本次不运行脚本的响应只有站点外壳，未核实职位、工作地和 JD。 | 仅保留低置信线索，或默认隐藏；不依据路径或摘要做技能分析。 |
| Q2-1 | [四川大学就业指导中心 · 杭州 Java/Spring Cloud 岗位候选](https://jy.scu.edu.cn/index/index/employjobdetail.html?data=MDAwMDAwMDAwMJG6n3_Ed6imi4qQtLh5eZmKubbSs4bddricp9CWi5qikaeWacSdqLqGfaK2w4iil5C4zNbGiL-E) | 杭州上城区；硕士要求；有职责、要求和截至 2027-01-30 的发布页有效期。本次保留的原页证据没有核实校招性质。 | 可用 JD，但只确认为杭州职位；不能因发布在高校就业网就计为校招命中。若用户指定本科，须另行筛选。 |
| Q2-2 | [杭州电子科技大学就业网 · 新中大 2027 届校园招聘简章](https://job.hdu.edu.cn/campus/view?id=9405) | 链接可打开，但属于招聘公告而非独立职位，页面明确标记 2026-10-07 过期；没有读到可分析的单岗位 JD。 | 不进在招结果；不把公告名称冒充具体岗位。 |

**观察**：初次 GET 6/6 返回 200，但并非全部有可用正文；四川大学的两个候选后续复查均出现 403，不能把单次成功当成稳定的服务端可读性。按「城市与类型有明确证据、原页有职责与要求、页面未标过期且显示有效期」的口径，Q1 有一条候选，Q2 有一条杭州 JD 但校招性质未核实。公开网页抽样支持继续验证，不代表两个目标都已通过，也不能外推来源覆盖。

## 3. 来源取舍

1. **首测四川大学就业指导中心，另测 1 个高校就业网。** 已有原页正文可用的成都、杭州正例，可先验证跨城市检索。具体是否允许程序读取、执行频率和重用范围，接入前再核查，公开可见并不等于可批量同步。
2. **国家大学生就业服务平台作为候选线索源。** 本次获得到过带完整 JD 的下线样本；不能只用品类、JD 完整度或搜索时间来判断在招。若接入，先复核能否稳定搜索到有效岗位及可用范围。
3. **企业官网外壳不优先做专用解析。** 先提供原始链接和手工补录；选择有可读公开详情、正式接口或已获授权的来源。不绕过登录、验证码或访问限制。

## 4. 博查的待验证项与复现方式

[官方 Web Search 文档](https://docs.bocha.cn/api-reference/web-search)列出 Bearer 认证、`include` 字符串（多域名以管道或逗号分隔）与摘要字段。文档不能证明实际召回、授权范围或时效；搜索正文摘要不是 JD。第一轮使用下面两个查询即可，不做循环采集。`BOCHA_API_KEY` 由本机环境注入，不写到文件、命令字面量、日志或聊天。

```powershell
if (-not $env:BOCHA_API_KEY) { throw 'BOCHA_API_KEY 未配置；未发起请求。' }
$queries = @('Java 后端开发 实习生', '杭州 Java 开发工程师 2027 届 校招')
foreach ($query in $queries) {
    $body = @{
        query = $query
        include = 'jy.scu.edu.cn|gdjy.hfut.edu.cn|job.hdu.edu.cn|www.ncss.cn'
        freshness = 'oneYear'
        count = 10
        summary = $true
    } | ConvertTo-Json -Compress
    $r = Invoke-RestMethod -Method Post -Uri 'https://api.bocha.cn/v1/web-search' `
        -Headers @{ Authorization = "Bearer $env:BOCHA_API_KEY" } `
        -ContentType 'application/json; charset=utf-8' -TimeoutSec 20 -Body $body
    [pscustomobject]@{ query = $query; code = $r.code; log_id = $r.log_id }
    $r.data.webPages.value | Select-Object name, url, datePublished
}
```

每条结果记录：返回域名、原链接是否可读、核实后的工作城市和岗位类型、JD 是否有职责及要求、来源的在招/下线/过期/未知标签。核对返回链接及跳转后域名仍在白名单内；对于失败或受限页面，不记为已核实。首轮不足时再各用一组同义词补搜，不改变硬条件。

**建议通过条件**：两类查询均能从真实接口取得至少一条「原链接可读、硬条件满足、可分析且未明确过期」的候选，且结果不越过来源白名单；保留命中数量、异常和耗时。至少再做一轮不同时间复测，才能讨论稳定性。如果平台只回摘要或可靠命中太少，仍可保留「在线发现 + 用户补 JD」，但不承诺自动补全，且须明确区分来源故障与零结果。
