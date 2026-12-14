package career.jobs;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import java.nio.file.*;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@SpringBootTest(properties={"career.account-mode=true","career.review.enabled=false","career.mailbox-dir=target/application-mail","spring.datasource.url=jdbc:h2:mem:applicationtracker;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password="})
class AccountApplicationTest {
    @Autowired JobStore jobs; @Autowired MockMvc mvc; @Autowired AccountService accounts; @Autowired AccountStore users; @Autowired ObjectMapper json; @Autowired JdbcTemplate db;
    final String base="/api/account/applications";
    Cookie user()throws Exception{
        var email=UUID.randomUUID()+"@qq.com";var id=accounts.challenge(email,"register");var mail=json.readTree(Files.readAllBytes(Path.of("target/application-mail",id+".json")));
        return new Cookie(AccountController.COOKIE,accounts.register(id,mail.get("code").asText(),"SyntheticPass23").token());
    }
    JsonNode call(Cookie user,MockHttpServletRequestBuilder req,Object body,int code)throws Exception{
        if(user!=null)req.cookie(user);if(body!=null)req.header("X-Career-Local","1").contentType("application/json").content(json.writeValueAsBytes(body));
        return json.readTree(mvc.perform(req).andExpect(status().is(code)).andReturn().getResponse().getContentAsByteArray());
    }
    @Test void recordsAndTimelineArePrivateAndVersioned()throws Exception{
        var a=user();var b=user();call(null,get(base),null,401);var initial=call(a,post(base),Map.of("title","后端","company","甲","followUpOn","2027-01-18","note","内推"),201);
        var row=initial.get("application");long id=row.get("id").asLong();long rev=row.get("revision").asLong();String path=base+"/"+id;
        assertThat(row.get("stage").asText()).isEqualTo("preparing");assertThat(initial.get("history")).hasSize(1);
        assertThat(call(b,get(base),null,200)).isEmpty();call(b,get(path),null,404);call(b,put(path),Map.of("revision",rev,"company","B","title","读不到"),404);call(b,post(path+"/stage"),Map.of("revision",rev,"stage","offer"),404);call(b,delete(path+"?revision="+rev),Map.of(),404);
        call(a,post(path+"/stage"),Map.of("revision",rev,"stage","err"),400);
        var submitted=call(a,post(path+"/stage"),Map.of("revision",rev,"stage","applied","note","已手工投递"),200);
        assertThat(submitted.get("history")).hasSize(2);assertThat(submitted.get("application").get("stage").asText()).isEqualTo("applied");
        call(a,post(path+"/stage"),Map.of("revision",rev,"stage","offer"),409);call(a,delete(path+"?revision="+rev),Map.of(),409);
        var edited=call(a,put(path),Map.of("revision",rev+1,"company","甲","title","研发","followUpOn","2027-02-15"),200);
        assertThat(edited.get("history")).hasSize(2);assertThat(edited.get("application").get("followUpOn").asText()).isEqualTo("2027-02-15");
        call(a,delete(path+"?revision="+(rev+2)),Map.of(),204);call(a,get(path),null,404);
        assertThat(db.queryForObject("select count(*) from application_stage_event where application_id=?",Integer.class,id)).isZero();
    }
    long saveJob(Cookie user,String kind)throws Exception{
        var key=UUID.randomUUID().toString();String line=JobFlowTest.line(key,"后端实习","测试公司","杭州","intern","","Java 开发","");
        jobs.importBatch(new JobImporter.Metadata(kind,key,java.time.LocalDate.of(2025,1,1),"测试许可","authorized".equals(kind)),(JobFlowTest.header+line).getBytes(java.nio.charset.StandardCharsets.UTF_8));
        var job=jobs.current(kind).stream().filter(j->j.row().externalId().equals(key)).findFirst().orElseThrow();
        return call(user,post("/api/account/saved"),Map.of("versionId",job.versionId(),"batchId",job.batchId()),200).get("id").asLong();
    }
    @Test void onlyOwnRealFavoritesCanBeLinkedAndUnsaveDoesNotEraseHistory()throws Exception{
        var a=user();var b=user();long real=saveJob(a,"authorized"),simulated=saveJob(a,"simulated");
        call(a,post(base),Map.of("savedJobId",simulated),400);call(b,post(base),Map.of("savedJobId",real),404);
        var data=call(a,post(base),Map.of("savedJobId",real,"company","ignored"),201).get("application");
        assertThat(data.get("company").asText()).isEqualTo("测试公司");assertThat(data.get("savedJobId").asLong()).isEqualTo(real);
        call(a,delete("/api/account/saved/"+real),Map.of(),204);
        var kept=call(a,get(base+"/"+data.get("id").asLong()),null,200);
        assertThat(kept.path("application").path("title").asText()).isEqualTo("后端实习");assertThat(kept.path("application").path("savedJobId").isNull()).isTrue();assertThat(kept.get("history")).hasSize(1);
    }
    long material(Cookie user){long owner=users.owner(user.getValue());long resume=ResumeStore.insert(db,"insert into resume_version(owner_id,body) values(?,?)",owner,"Java");
        long wb=ResumeStore.insert(db,"insert into workbench(owner_id,resume_version_id,saved_reference,job_title,company,job_snapshot) values(?,?,0,'研发','例','{}')",owner,resume);
        String preview=UUID.randomUUID().toString();db.update("insert into material_preview(token,workbench_id,payload,expires_at,consumed) values(?,?,'{}',?,true)",preview,wb,Timestamp.from(Instant.now()));
        return ResumeStore.insert(db,"insert into saved_material(preview_token,accepted_text,current_text) values(?,?,?)",preview,"原稿","已发送版本");}
    @Test void materialAssociationIsFrozenAndScoped()throws Exception{
        var a=user();var b=user();long m=material(a);var input=Map.of("company","乙","title","研发","materialId",m);
        assertThat(call(a,get(base),null,200)).isEmpty();assertThat(call(b,get(base+"/material-options"),null,200)).isEmpty();call(b,post(base),input,404);
        var detail=call(a,post(base),input,201);assertThat(detail.get("materialText").asText()).isEqualTo("已发送版本");var path=base+"/"+detail.path("application").path("id").asLong();
        db.update("update saved_material set current_text='编辑后的新版本' where id=?",m);assertThat(call(a,get(path),null,200).get("materialText").asText()).isEqualTo("已发送版本");
        db.update("delete from saved_material where id=?",m);assertThat(call(a,get(path),null,200).get("materialText").asText()).isEqualTo("已发送版本");
        call(a,post(base),Map.of("company"," ","title","空"),400);call(a,post(base),Map.of("savedJobId",99999),404);
    }
}
