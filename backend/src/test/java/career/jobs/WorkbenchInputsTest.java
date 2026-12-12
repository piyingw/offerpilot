package career.jobs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:workbench;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver"})
@AutoConfigureMockMvc
class WorkbenchInputsTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JobStore jobs;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean ModelGateway gateway;

    @BeforeEach void clean() {
        jdbc.update("delete from workbench"); jdbc.update("delete from resume_version");
        for (String t : new String[]{"saved_job","job_entry","job_observation","job_version","import_batch"}) jdbc.update("delete from " + t);
    }
    long resume(String text, Long base) throws Exception {
        var body = json.createObjectNode().put("text", text);
        if (base != null) body.put("baseVersionId",base);
        return response(write(post("/api/resume/versions"),body), 201).path("id").asLong();
    }
    JobStore.Saved job(String requirement) {
        var rows = JobFlowTest.line("job01","Java 开发实习生","合成公司","杭州","intern","",requirement, "");
        byte[] csv=(JobFlowTest.header+rows).getBytes(java.nio.charset.StandardCharsets.UTF_8);
        jobs.importBatch(new JobImporter.Metadata("simulated","m2-demo",LocalDate.of(2025,1,1),"",false), csv);
        var current=jobs.current("simulated").getFirst(); return jobs.save(current.versionId(),current.batchId());
    }
    JsonNode response(MockHttpServletRequestBuilder req,int expected) throws Exception {
        return json.readTree(mvc.perform(req).andExpect(status().is(expected)).andReturn().getResponse().getContentAsByteArray());
    }
    MockHttpServletRequestBuilder write(MockHttpServletRequestBuilder req,JsonNode body) throws Exception {
        return req.header("X-Career-Local","1").contentType("application/json").content(json.writeValueAsBytes(body));
    }
    @Test void freezesInputsAndSafelyDeletesOnlyWorkbench() throws Exception {
        long v=resume("参与 Java 事务开发",null);
        var saved=job(""); jobs.updateJd(saved.id(), "", "独立排查 MySQL 慢查询");
        var request=json.createObjectNode().put("savedId",saved.id()).put("resumeVersionId",v);
        long id=response(write(post("/api/workbenches"),request),201).path("id").asLong();
        resume("熟悉 MyBatis",v);
        jobs.updateJd(saved.id(), "", "熟悉 Redis"); jobs.unsave(saved.id());
        var detail=response(get("/api/workbenches/{id}",id),200);
        assertThat(detail.path("jobSnapshot").path("userRequirements").asText()).isEqualTo("独立排查 MySQL 慢查询");
        assertThat(detail.path("resume").path("text").asText()).isEqualTo("参与 Java 事务开发");
        response(delete("/api/resume").header("X-Career-Local","1"),409);
        mvc.perform(delete("/api/workbenches/{id}",id).header("X-Career-Local","1")).andExpect(status().isNoContent());
        response(get("/api/workbenches/{id}",id),404);
        mvc.perform(delete("/api/resume").header("X-Career-Local","1")).andExpect(status().isNoContent());
        assertThat(jobs.current("simulated")).hasSize(1);
    }
    @Test void rejectsStaleResumeAndMissingJd() throws Exception {
        response(write(post("/api/resume/versions"),json.createObjectNode().put("text"," ")),400);
        long v=resume("熟悉 Java",null); resume("熟悉 Java 和 Spring",v);
        response(write(post("/api/resume/versions"),json.createObjectNode().put("baseVersionId",v).put("text","旧编辑")),409);
        var saved=job("待补充");
        var request=json.createObjectNode().put("savedId",saved.id()).put("resumeVersionId",v);
        response(write(post("/api/workbenches"),request),422);
        request.put("savedId",-1); response(write(post("/api/workbenches"),request),404);
    }
    private long openForModel() throws Exception {
        long v=resume("熟悉 MySQL😀。热线 13800138000，邮件 candidate@example.org",null);
        var saved=job("独立排查 MySQL 慢查询");
        return response(write(post("/api/workbenches"),json.createObjectNode().put("savedId",saved.id()).put("resumeVersionId",v)),201).path("id").asLong();
    }
    @Test void modelRequiresExplicitConsentAndReportsOnlyValidatedReferences() throws Exception {
        long id=openForModel();
        response(write(post("/api/workbenches/{id}/gap",id),json.createObjectNode()),400);
        verifyNoInteractions(gateway);
        var reply=json.createObjectNode().put("modelMode","fixture").put("modelId","regression");
        var item=reply.putArray("items").addObject().put("jdRef","J2").put("requirement","独立排查 MySQL 慢查询")
            .put("importance","required").put("status","partial").put("reason","只有熟悉的描述").put("suggestion","补入真实项目证据");
        item.putArray("resumeRefs").add("R1");
        when(gateway.request(eq("/m2/gap"),any())).thenAnswer(call->{
            String payload=json.writeValueAsString(call.getArgument(1));
            assertThat(payload).doesNotContain("candidate@example.org","13800138000"); return reply;
        });
        var consent=json.createObjectNode().put("allowProvider",true);
        var report=response(write(post("/api/workbenches/{id}/gap",id),consent),201);
        assertThat(report.path("items").get(0).path("resumeEvidence").get(0).path("text").asText()).isEqualTo("熟悉 MySQL😀。");
        item.putArray("resumeRefs").add("R999");
        response(write(post("/api/workbenches/{id}/gap",id),consent),502);
        assertThat(response(get("/api/workbenches/{id}/gap",id),200).size()).isEqualTo(1);
    }
    @Test void materialRequiresConfirmationAndKeepsGeneratedFactsReadOnly() throws Exception {
        long id=openForModel();
        var input=json.createObjectNode().put("allowProvider",true).put("kind","cover_letter");
        var selection=json.createObjectNode().put("modelMode","fixture").put("modelId","regression");
        selection.putArray("resumeRefs").add("R1"); selection.putArray("missingJdRefs").add("J2");
        selection.put("claims","主导迁移使性能提高 30%");
        when(gateway.request(eq("/m2/material"),any())).thenReturn(selection);
        var preview=response(write(post("/api/workbenches/{id}/materials/preview",id),input),201);
        assertThat(preview.path("generatedText").asText()).contains("熟悉 MySQL😀。").doesNotContain("30%","主导","candidate@example.org");
        assertThat(response(get("/api/workbenches/{id}/materials",id),200).size()).isZero();
        var discard=response(write(post("/api/workbenches/{id}/materials/preview",id),input),201);
        var discarded=discard.path("previewId").asText();
        mvc.perform(delete("/api/workbenches/{id}/materials/preview/{token}",id,discarded).header("X-Career-Local","1")).andExpect(status().isNoContent());
        response(write(post("/api/workbenches/{id}/materials",id),json.createObjectNode().put("previewId",discarded).put("text","不能保存关闭的预览")),404);
        var confirm=json.createObjectNode().put("previewId",preview.path("previewId").asText()).put("text","用户最终稿");
        var saved=response(write(post("/api/workbenches/{id}/materials",id),confirm),200);
        long material=saved.path("id").asLong();
        assertThat(saved.path("userEdited").asBoolean()).isTrue();
        assertThat(response(write(post("/api/workbenches/{id}/materials",id),confirm),200).path("id").asLong()).isEqualTo(material);
        confirm.put("text","冲突稿"); response(write(post("/api/workbenches/{id}/materials",id),confirm),409);
        var updated=response(write(put("/api/workbenches/{id}/materials/{materialId}",id,material),json.createObjectNode().put("text","第二版用户稿")),200);
        assertThat(updated.path("generatedText").asText()).isEqualTo(saved.path("generatedText").asText());
        mvc.perform(delete("/api/workbenches/{id}/materials/{materialId}",id,material).header("X-Career-Local","1")).andExpect(status().isNoContent());
        assertThat(response(get("/api/workbenches/{id}/materials",id),200).size()).isZero();
        response(write(post("/api/workbenches/{id}/materials",id),confirm),409);
    }

    @Test void authorizedJobNeedsSeparateDisclosurePermission() throws Exception {
        var row = JobFlowTest.line("job01","Java 开发实习生","合成公司","杭州","intern","","熟悉 MySQL", "");
        jobs.importBatch(new JobImporter.Metadata("authorized","m2-authorized",LocalDate.of(2025,1,1),"仅限本地检索测试",true),
            (JobFlowTest.header+row).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var j=jobs.current("authorized").getFirst(); var saved=jobs.save(j.versionId(),j.batchId());
        var create=json.createObjectNode().put("savedId",saved.id()).put("resumeVersionId",resume("熟悉 MySQL",null));
        long id=response(write(post("/api/workbenches"),create),201).path("id").asLong();
        var request=json.createObjectNode().put("allowProvider",true).put("kind","cover_letter");
        response(write(post("/api/workbenches/{id}/gap",id),request),403);
        response(write(post("/api/workbenches/{id}/materials/preview",id),request),403);
        verifyNoInteractions(gateway);
    }

    @Test void markdownStaysExactAndDisclosureMapsToFrozenSourceWithoutCallingModel() throws Exception {
        String text="\uFEFF  # 学生\r\n\r\n## 专业技能\r\n- 熟悉 MySQL。\r\n联系 candidate@example.org\r\n\r\n# 项目经历\r\n### 订单服务\r\n开发接口，\r\n编写集成测试。\r\n";
        long v=resume(text,null);
        assertThat(response(get("/api/resume/versions/{id}",v),200).path("text").asText()).isEqualTo(text);
        var saved=job("独立排查慢查询");
        long wb=response(write(post("/api/workbenches"),json.createObjectNode().put("savedId",saved.id()).put("resumeVersionId",v)),201).path("id").asLong();
        resume("不同版本",v);
        var body=response(get("/api/workbenches/{id}/disclosure",wb).header("X-Career-Local","1"),200);
        var refs=body.path("resumeFragments");
        assertThat(refs.get(0).path("section").asText()).isEqualTo("专业技能");
        assertThat(refs.get(0).path("lineStart").asInt()).isEqualTo(4);
        assertThat(refs.get(refs.size()-1).path("lineStart").asInt()).isEqualTo(9);
        assertThat(refs.get(refs.size()-1).path("lineEnd").asInt()).isEqualTo(10);
        assertThat(refs.get(refs.size()-1).path("section").asText()).isEqualTo("项目经历 › 订单服务");
        assertThat(body.toString()).doesNotContain("candidate@example.org","不同版本");
        verifyNoInteractions(gateway);
    }

    @Test void pendingRowsCannotClaimEvidenceOrMakeAReportOfTheirOwn() throws Exception {
        long id=openForModel();
        var reply=json.createObjectNode().put("modelMode","fixture").put("modelId","regression");
        var items=reply.putArray("items");
        var pending=items.addObject().put("jdRef","J2").put("requirement","独立排查 MySQL 慢查询").put("importance","required")
            .put("status","pending").put("reason","无法校验").put("suggestion","核对原文");
        pending.putArray("resumeRefs");
        when(gateway.request(eq("/m2/gap"),any())).thenReturn(reply);
        var consent=json.createObjectNode().put("allowProvider",true);
        response(write(post("/api/workbenches/{id}/gap",id),consent),502);
        var good=pending.deepCopy().put("jdRef","J2").put("requirement","MySQL 慢查询").put("status","supported");good.putArray("resumeRefs").add("R1");items.add(good);
        var report=response(write(post("/api/workbenches/{id}/gap",id),consent),201);
        assertThat(report.path("items").get(0).path("status").asText()).isEqualTo("pending");
        pending.put("requirement","持有 PMP 证书");
        response(write(post("/api/workbenches/{id}/gap",id),consent),502);
        pending.put("requirement","独立排查 MySQL 慢查询");
        pending.putArray("resumeRefs").add("R1");
        response(write(post("/api/workbenches/{id}/gap",id),consent),502);
        assertThat(response(get("/api/workbenches/{id}/gap",id),200).size()).isEqualTo(1);
    }

}
