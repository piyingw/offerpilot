package career.jobs;

import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.Cookie;
import java.nio.file.*;
import java.util.*;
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

@SpringBootTest(properties={"career.account-mode=true","career.review.enabled=false","career.mailbox-dir=target/m4-growth-mail","spring.datasource.url=jdbc:h2:mem:m4Growth;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password="})
@AutoConfigureMockMvc
class GrowthFlowTest {
    static final String BASE="/api/account/growth", PLANS=BASE+"/plans";
    @Autowired AccountService accounts; @Autowired AccountStore owners; @Autowired JdbcTemplate db; @Autowired MockMvc mvc; @Autowired ObjectMapper json;
    Cookie user()throws Exception{
        String email=UUID.randomUUID()+"@qq.com",id=accounts.challenge(email,"register");
        var mail=json.readTree(Files.readAllBytes(Path.of("target/m4-growth-mail",id+".json")));
        return new Cookie(AccountController.COOKIE,accounts.register(id,mail.get("code").asText(),"SyntheticPass23").token());
    }
    JsonNode call(Cookie c,MockHttpServletRequestBuilder r,Object body,int status)throws Exception{
        if(c!=null)r.cookie(c);if(body!=null)r.header("X-Career-Local","1").contentType("application/json").content(json.writeValueAsBytes(body));
        var out=mvc.perform(r).andExpect(status().is(status)).andReturn().getResponse();return json.readTree(out.getContentAsByteArray());
    }
    @Test void manualTasksRoundtripConflictAndIsolation()throws Exception{
        var a=user();var b=user();call(null,get(PLANS),null,401);call(a,post(PLANS),Map.of("skill","  ","title","练习"),400);
        var input=new HashMap<String,Object>(Map.of("skill","SQL","title","解释执行计划","dueDate","2026-12-30","priority","high","note","核对 EXPLAIN"));
        var one=call(a,post(PLANS),input,201);String path=PLANS+"/"+one.get("id").asLong();long rev=one.get("revision").asLong();
        assertThat(one.get("status").asText()).isEqualTo("todo");assertThat(one.get("sources")).isEmpty();assertThat(one.get("dueDate").asText()).isEqualTo("2026-12-30");
        input.put("revision",rev);input.put("status","done");call(b,put(path),input,404);call(b,delete(path+"?revision="+rev),Map.of(),404);assertThat(call(b,get(PLANS),null,200)).isEmpty();
        var done=call(a,put(path),input,200);assertThat(done.get("completedAt").isNull()).isFalse();call(a,put(path),input,409);call(a,delete(path+"?revision="+rev),Map.of(),409);
        input.put("revision",done.get("revision").asLong());input.put("status","doing");var reopened=call(a,put(path),input,200);assertThat(reopened.get("completedAt").isNull()).isTrue();
        call(a,delete(path+"?revision="+reopened.get("revision").asLong()),Map.of(),204);assertThat(call(a,get(PLANS),null,200)).isEmpty();
    }
    long workbench(long owner,String job){long resume=ResumeStore.insert(db,"insert into resume_version(owner_id,body) values(?,?)",owner,"练习");return ResumeStore.insert(db,"insert into workbench(owner_id,resume_version_id,saved_reference,job_title,company,job_snapshot) values(?,?,0,?,'测试企业','{}')",owner,resume,job);}
    @Test void crossJobEvidenceComesOnlyFromOwnedConfirmedSources()throws Exception{
        var a=user();var b=user();long owner=owners.owner(a.getValue());long w1=workbench(owner,"数据库开发"),w2=workbench(owner,"Java 后端");
        long session=ResumeStore.insert(db,"insert into interview_session(workbench_id,mode,state) values(?,'practice','finished')",w1); String review=UUID.randomUUID().toString();
        db.update("insert into interview_review(id,session_id,mode,graph_version,state,snapshot) values(?,?,'practice',1,'completed','{}')",review,session);
        db.update("insert into interview_learning_task(review_id,suggestion_id,title,turn_no,quote) values(?,'S1','分析查询计划',1,'我用 EXPLAIN 比较查询')",review);
        String payload="{\"items\":[{\"status\":\"partial\",\"requirement\":\"验证索引\",\"suggestion\":\"实测覆盖索引\",\"jdEvidence\":{\"text\":\"能验证覆盖索引\"}}]}";
        long report=ResumeStore.insert(db,"insert into gap_report(workbench_id,payload) values(?,?)",w2,payload);
        var keys=List.of("review:"+session+":S1","gap:"+report+":0"); var body=new HashMap<String,Object>(Map.of("skill","SQL","title","跨岗位索引练习","sourceKeys",keys));
        assertThat(call(a,get(BASE+"/sources"),null,200)).hasSize(2);assertThat(call(b,get(BASE+"/sources"),null,200)).isEmpty();call(b,post(PLANS),body,404);
        var one=call(a,post(PLANS),body,201);assertThat(one.path("sources")).hasSize(2);assertThat(one.path("sources").toString()).contains("我用 EXPLAIN 比较查询","能验证覆盖索引","数据库开发","Java 后端");
        call(a,post(PLANS),body,409);db.update("delete from workbench where id=?",w2);
        body.put("revision",one.get("revision").asLong());body.put("status","done"); assertThat(call(a,put(PLANS+"/"+one.get("id").asLong()),body,200).get("sources")).hasSize(2);
    }
}
