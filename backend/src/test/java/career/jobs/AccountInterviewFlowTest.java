package career.jobs;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties={"career.account-mode=true","career.review.enabled=false","career.mailbox-dir=target/account-interview-mail","spring.datasource.url=jdbc:h2:mem:accountInterviewFlow;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password="})
@AutoConfigureMockMvc
class AccountInterviewFlowTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JobStore jobs;
    @Autowired AccountService accounts;
    @Autowired JdbcTemplate db;
    Cookie user()throws Exception{
        String email=UUID.randomUUID()+"@qq.com",id=accounts.challenge(email,"register");
        var mail=json.readTree(Files.readAllBytes(Path.of("target/account-interview-mail",id+".json")));
        return new Cookie(AccountController.COOKIE,accounts.register(id,mail.get("code").asText(),"SyntheticPass23").token());
    }
    JsonNode call(Cookie cookie,MockHttpServletRequestBuilder request,Object body,int statusCode)throws Exception{
        if(cookie!=null)request.cookie(cookie);
        if(body!=null)request.header("X-Career-Local","1").contentType("application/json").content(json.writeValueAsBytes(body));
        var result=mvc.perform(request).andExpect(status().is(statusCode)).andReturn().getResponse();
        return json.readTree(result.getContentAsByteArray());
    }
    Map<String,Object> selection(Cookie cookie)throws Exception{
        String id=UUID.randomUUID().toString();String row=JobFlowTest.line(id,"Java实习","测试企业","杭州","intern","","熟悉 SQL 与 Java。","");
        jobs.importBatch(new JobImporter.Metadata("simulated",id,LocalDate.of(2025,1,1),"",false),(JobFlowTest.header+row).getBytes(StandardCharsets.UTF_8));
        var job=jobs.current("simulated").stream().filter(j->j.row().externalId().equals(id)).findFirst().orElseThrow();
        var resume=call(cookie,post("/api/account/resume/versions"),Map.of("text","项目：负责 SQL 查询优化。"),201);
        return Map.of("versionId",job.versionId(),"batchId",job.batchId(),"resumeVersionId",resume.path("id").asLong(),"mode","practice");
    }
    @Test void preparationIsPrivateAndConsentGated()throws Exception{
        var a=user();var b=user();var selected=selection(a);
        var saved=call(a,post("/api/account/saved"),Map.of("versionId",selected.get("versionId"),"batchId",selected.get("batchId")),200);
        var input=Map.of("savedId",saved.path("id").asLong(),"resumeVersionId",selected.get("resumeVersionId"));
        String base="/api/account/workbenches";
        call(null,get(base),null,401);call(b,post(base),input,404);
        var created=call(a,post(base),input,201);String path=base+"/"+created.path("id").asLong();
        assertThat(call(a,get(base),null,200)).hasSize(1);assertThat(call(b,get(base),null,200)).isEmpty();
        for(String suffix:List.of("","/disclosure","/gap","/materials"))call(b,get(path+suffix),null,404);
        call(b,post(path+"/gap"),Map.of("allowProvider",true,"allowJobDisclosure",true),404);
        call(b,delete(path),Map.of(),404);
        call(b,post(path+"/materials/preview"),Map.of("kind","cover_letter","allowProvider",true),404);
        call(b,put(path+"/materials/1"),Map.of("text","未授权修改"),404);
        call(a,post(path+"/gap"),Map.of("allowProvider",false),400);
        call(a,post(path+"/materials/preview"),Map.of("kind","cover_letter","allowProvider",false),400);
        assertThat(call(a,get(path+"/gap"),null,200)).isEmpty();
        call(a,get(path+"/disclosure"),null,200);call(a,get(path+"/materials"),null,200);
        // Simulate only the provider output; the normal account material save and ledger reads are real.
        var tracked=call(a,post("/api/account/applications"),Map.of("company","验收企业","title","研发岗位"),201);
        String preview=UUID.randomUUID().toString();long wb=created.path("id").asLong();
        var payload=new MaterialService.Preview(preview,"cover_letter","合成求职信",List.of(),List.of(),"fixture","local");
        db.update("insert into material_preview(token,workbench_id,payload,expires_at,consumed) values(?,?,?,?,false)",preview,wb,json.writeValueAsString(payload),java.sql.Timestamp.from(java.time.Instant.now().plusSeconds(600)));
        call(a,post(path+"/materials"),Map.of("previewId",preview,"text","确认另存的合成求职信"),200);
        assertThat(call(a,get("/api/account/applications/"+tracked.path("application").path("id").asLong()),null,200)).isEqualTo(tracked);
        call(a,delete(path),Map.of(),204);assertThat(call(a,get(base),null,200)).isEmpty();
        call(null,get("/api/account/learning-tasks"),null,401);assertThat(call(b,get("/api/account/learning-tasks"),null,200)).isEmpty();
    }
    @Test void sessionScopeDraftCompletionAndReview()throws Exception{
        var a=user();var b=user();var selection=selection(a);
        var tracker=call(a,post("/api/account/applications"),Map.of("company","测试用企业","title","手工登记申请"),201);
        var tracked="/api/account/applications/"+tracker.path("application").path("id").asLong();
        call(null,get("/api/interviews"),null,401);
        call(b,post("/api/interview-previews"),selection,404);
        var preview=call(a,post("/api/interview-previews"),selection,200);
        var create=Map.of("previewToken",preview.path("previewToken").asText(),"requestKey",UUID.randomUUID().toString());
        call(b,post("/api/interviews"),create,404);
        var created=call(a,post("/api/interviews"),create,201);long id=created.path("id").asLong();assertThat(id).isPositive();
        var route="/api/interviews/"+id; assertThat(call(a,post("/api/interviews"),create,201).path("id").asLong()).isEqualTo(id);
        call(a,post("/api/interviews"),Map.of("previewToken",create.get("previewToken"),"requestKey","different-command"),409);
        assertThat(call(b,get("/api/interviews"),null,200)).isEmpty();
        for(var suffix:List.of("","/draft","/context","/review","/review/disclosure"))call(b,get(route+suffix),null,404);
        for(var suffix:List.of("/next","/finish","/answers","/answer-disclosure","/review","/review/retry","/review/decision"))call(b,post(route+suffix),Map.of(),404);
        call(b,put(route+"/draft"),Map.of(),404);
        call(a,get("/api/workbenches/"+created.path("workbenchId").asLong()+"/interviews/"+id),null,404);
        var question=call(a,post(route+"/next"),Map.of("expectedRevision",created.path("revision").asLong()),200);
        var draft=Map.of("number",1,"answer","尚未提交的草稿","expectedRevision",question.path("revision").asLong());
        var saved=call(a,put(route+"/draft"),draft,200);call(a,put(route+"/draft"),draft,409);
        assertThat(call(a,get(route),null,200).path("draft").asText()).isEqualTo("尚未提交的草稿");
        var answer=call(a,post(route+"/answers"),Map.of("expectedRevision",saved.path("revision").asLong(),"number",1,"answer","我用 EXPLAIN 验证查询。","requestKey","answer-command"),200);
        assertThat(answer.path("draft").asText()).isEmpty();
        var finish=call(a,post(route+"/finish"),Map.of("expectedRevision",answer.path("revision").asLong()),200);
        assertThat(finish.path("state").asText()).isEqualTo("finished");
        call(a,get(route+"/review"),null,204);var review=call(a,post(route+"/review"),Map.of("mode","practice"),202);
        assertThat(review.path("state").asText()).isEqualTo("queued");
        assertThat(call(a,get("/api/interviews?bucket=finished"),null,200).get(0).path("reviewState").asText()).isEqualTo("queued");
        call(a,post(route+"/review/decision"),Map.of("expectedRevision",0,"selected",Map.of()),409);
        // Simulate the worker marking an interrupted run recoverable, then exercise the real retry command.
        db.update("update interview_review set state='recoverable' where session_id=?",id);
        call(a,post(route+"/review/retry"),Map.of("expectedRevision",review.get("revision").asLong()),202);
        assertThat(call(a,get(tracked),null,200)).isEqualTo(tracker);
    }
    @Test void expiredAndConflictingPreviewsDoNotCreateNewSessions()throws Exception{
        var a=user();var selection=selection(a);
        var p=call(a,post("/api/interview-previews"),selection,200);String expired=p.path("previewToken").asText();
        db.update("update account_interview_preview set expires_at=0 where token=?",expired);
        call(a,post("/api/interviews"),Map.of("previewToken",expired,"requestKey","stale-key"),409);
        String token=call(a,post("/api/interview-previews"),selection,200).path("previewToken").asText();
        Map<String,String> command=Map.of("previewToken",token,"requestKey","same-command");
        try(var pool=Executors.newFixedThreadPool(2)){
            Callable<Long> submit=()->call(a,post("/api/interviews"),command,201).path("id").asLong();
            var first=pool.submit(submit);var second=pool.submit(submit);
            assertThat(first.get(10,TimeUnit.SECONDS)).isEqualTo(second.get(10,TimeUnit.SECONDS));
        }
        String second=call(a,post("/api/interview-previews"),selection,200).path("previewToken").asText();
        call(a,post("/api/interviews"),Map.of("previewToken",second,"requestKey","same-command"),409);
        assertThat(call(a,get("/api/interviews"),null,200)).hasSize(1);
    }
}
