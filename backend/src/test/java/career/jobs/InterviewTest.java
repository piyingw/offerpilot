package career.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.http.HttpStatus.BAD_GATEWAY;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:interview;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "career.review.enabled=false","spring.datasource.username=sa","spring.datasource.password=","spring.datasource.driver-class-name=org.h2.Driver"})
@AutoConfigureMockMvc
class InterviewTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;
    @Autowired JobStore jobs;
    @Autowired ResumeStore resumes;
    @Autowired WorkbenchStore workbenches;
    @MockitoBean ModelGateway gateway;
    @Autowired InterviewReviewStore reviewStore;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    long workbench(){return workbench("simulated");}
    long workbench(String kind) {
        var csv=(JobFlowTest.header+JobFlowTest.line("m3-job","Java 开发实习生","合成公司","杭州","intern","","熟悉 Java 与 MySQL。", ""));
        jobs.importBatch(new JobImporter.Metadata(kind,"m3-demo",LocalDate.of(2025,1,1),"合成权限测试",true),csv.getBytes(StandardCharsets.UTF_8));
        var current=jobs.current(kind).getFirst();
        var saved=jobs.save(current.versionId(),current.batchId());
        var resume=resumes.history();
        long version=resume.latestId()==null ? resumes.append(null,"熟悉 MySQL，联系 test@example.invalid。").id() : resume.latestId();
        return workbenches.create(saved.id(),version).id();
    }
    String root(long wb){return "/api/workbenches/"+wb+"/interviews";}
    JsonNode call(MockHttpServletRequestBuilder req,int code) throws Exception {
        return mapper.readTree(mvc.perform(req).andExpect(status().is(code)).andReturn().getResponse().getContentAsByteArray());
    }
    JsonNode send(String path,Object body,int code) throws Exception {
        return call(post(path).header("X-Career-Local","1").contentType("application/json").content(mapper.writeValueAsBytes(body)),code);
    }
    long rev(JsonNode s){return s.path("revision").asLong();}

    @Test void practicePersistsAnswerAndSupportsReplaySkipFinish() throws Exception {
        var base=root(workbench());
        var session=send(base,Map.of("mode","practice"),201);
        var route=base+"/"+session.path("id").asLong();
        var first=send(route+"/next",Map.of("expectedRevision",rev(session)),200);
        assertThat(first.path("state").asText()).isEqualTo("awaiting_answer");
        assertThat(first.path("turns").get(0).path("question").asText()).isNotBlank();
        var command=Map.of("expectedRevision",rev(first),"number",1,"requestKey","s01-first-answer","answer","我会先看 EXPLAIN。","skip",false);
        var answered=send(route+"/answers",command,200);
        assertThat(answered.path("state").asText()).isEqualTo("needs_question");
        assertThat(call(get(route),200).path("turns").get(0).path("answer").asText()).isEqualTo("我会先看 EXPLAIN。");
        assertThat(send(route+"/answers",command,200)).isEqualTo(answered);
        send(route+"/answers",Map.of("expectedRevision",rev(first),"number",1,"requestKey","s01-first-answer","answer","已经不同","skip",false),409);
        send(route+"/next",Map.of("expectedRevision",rev(first)),409);
        var second=send(route+"/next",Map.of("expectedRevision",rev(answered)),200);
        var skipped=send(route+"/answers",Map.of("expectedRevision",rev(second),"number",2,"requestKey","s01-skip-second","skip",true),200);
        assertThat(skipped.path("turns").get(1).path("disposition").asText()).isEqualTo("skipped");
        var finished=send(route+"/finish",Map.of("expectedRevision",rev(skipped)),200);
        assertThat(finished.path("state").asText()).isEqualTo("finished");
        send(route+"/next",Map.of("expectedRevision",rev(finished)),409);
        call(get(base),200);
        call(get(root(workbench())+"/"+session.path("id").asLong()),404);
        verifyNoInteractions(gateway);
    }

    @Test void modelFailureLeavesAnswerAndRejectsUnapprovedDisclosure() throws Exception {
        var base=root(workbench());
        send(base,Map.of("mode","deepseek"),400);
        verifyNoInteractions(gateway);
        var session=send(base,Map.of("mode","deepseek","allowProvider",true),201);
        var route=base+"/"+session.path("id").asLong();
        var firstModel=mapper.readTree("{\"question\":\"你怎么排查慢查询？\",\"kind\":\"main\",\"modelMode\":\"fixture\",\"modelId\":\"test-interviewer\"}");
        var follow=mapper.readTree("{\"question\":\"EXPLAIN 中先看什么？\",\"kind\":\"follow_up\",\"modelMode\":\"fixture\",\"modelId\":\"test-interviewer\"}");
        when(gateway.request(eq("/m3/question"),any())).thenReturn(firstModel).thenThrow(new ResponseStatusException(BAD_GATEWAY,"fixture timeout")).thenAnswer(invocation->{
            var outgoing=mapper.valueToTree(invocation.getArgument(1)).toString();
            assertThat(outgoing).contains("[邮箱已隐藏]","EXPLAIN").doesNotContain("test@example.invalid","answer@example.invalid");
            return follow;
        });
        var first=send(route+"/next",Map.of("expectedRevision",rev(session)),200);
        var disclosure=send(route+"/answer-disclosure",Map.of("expectedRevision",rev(first),"number",1,"answer","先看 EXPLAIN：answer@example.invalid"),200);
        assertThat(disclosure.path("text").asText()).isEqualTo("先看 EXPLAIN：[邮箱已隐藏]");
        verify(gateway,times(1)).request(eq("/m3/question"),any());
        send(route+"/answers",Map.of("expectedRevision",rev(first),"number",1,"requestKey","model-answer-1","answer","先看 EXPLAIN：answer@example.invalid"),400);
        var answer=send(route+"/answers",Map.of("expectedRevision",rev(first),"number",1,"requestKey","model-answer-1","answer","先看 EXPLAIN：answer@example.invalid","allowAnswerDisclosure",true),200);
        send(route+"/next",Map.of("expectedRevision",rev(answer)),502);
        var recovered=call(get(route),200);
        assertThat(recovered).isEqualTo(answer);
        var second=send(route+"/next",Map.of("expectedRevision",rev(recovered)),200);
        assertThat(second.path("turns").size()).isEqualTo(2);
        assertThat(second.path("turns").get(1).path("kind").asText()).isEqualTo("follow_up");
        assertThat(second.path("turns").get(1).path("modelMode").asText()).isEqualTo("fixture");
    }

    @Test void practiceStopsAtFourthMainQuestion() throws Exception {
        var base=root(workbench());
        var state=send(base,Map.of("mode","practice"),201);
        var route=base+"/"+state.path("id").asLong();
        for(int number=1;number<=4;number++){
            state=send(route+"/next",Map.of("expectedRevision",rev(state)),200);
            assertThat(state.path("turns").size()).isEqualTo(number);
            state=send(route+"/answers",Map.of("expectedRevision",rev(state),"number",number,"requestKey","skip-item-"+number,"skip",true),200);
        }
        assertThat(state.path("state").asText()).isEqualTo("finished");
        send(route+"/next",Map.of("expectedRevision",rev(state)),409);
        verifyNoInteractions(gateway);
    }

    @Test void locallyAuthorizedJobNeedsSeparateExternalApproval() throws Exception {
        var base=root(workbench("authorized"));
        send(base,Map.of("mode","deepseek","allowProvider",true),403);
        assertThat(call(get(base),200).size()).isZero();
        send(base,Map.of("mode","practice"),201);
        send(base,Map.of("mode","deepseek","allowProvider",true,"allowJobDisclosure",true),201);
        verifyNoInteractions(gateway);
    }

    @Test void finishingDuringGenerationRejectsLateQuestion() throws Exception {
        var base=root(workbench());
        var session=send(base,Map.of("mode","deepseek","allowProvider",true),201);
        var route=base+"/"+session.path("id").asLong();
        var entered=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        when(gateway.request(eq("/m3/question"),any())).thenAnswer(call->{
            entered.countDown();
            if(!release.await(8,TimeUnit.SECONDS))throw new IllegalStateException("Test did not release provider latch");
            return mapper.readTree("{\"question\":\"是否会被晚到写入？\",\"kind\":\"main\",\"modelMode\":\"fixture\",\"modelId\":\"late\"}");
        });
        var late=CompletableFuture.runAsync(()->{
            try{send(route+"/next",Map.of("expectedRevision",rev(session)),409);}
            catch(Exception e){throw new IllegalStateException(e);}
        });
        try{
            assertThat(entered.await(5,TimeUnit.SECONDS)).isTrue();
            var finished=send(route+"/finish",Map.of("expectedRevision",rev(session)),200);
            assertThat(finished.path("state").asText()).isEqualTo("finished");
        }finally{release.countDown();}
        late.get(10,TimeUnit.SECONDS);
        assertThat(call(get(route),200).path("turns").isEmpty()).isTrue();
    }

    String finishedReview() throws Exception {
        var base=root(workbench());
        var created=send(base,Map.of("mode","practice"),201);
        var session=base+"/"+created.path("id").asLong();
        send(session+"/review",Map.of("mode","practice"),409);
        var question=send(session+"/next",Map.of("expectedRevision",rev(created)),200);
        var answered=send(session+"/answers",Map.of("expectedRevision",rev(question),"number",1,"requestKey","review-answer","answer","用 EXPLAIN：demo@example.invalid"),200);
        send(session+"/finish",Map.of("expectedRevision",rev(answered)),200);
        return session+"/review";
    }
    void pauseReview(InterviewReviewStore.Row run) {
        var proof=Map.of("number",1,"quote","用 EXPLAIN","comment","能提出检查执行计划");
        var branch=Map.of("summary","合成评估","evidence",List.of(proof),"modelMode","fixture");
        var result=Map.of("state","awaiting_confirmation","done",List.of("technical","expression","coverage"),"report",Map.of(
            "branches",Map.of("technical",branch,"expression",branch,"coverage",branch),"suggestions",List.of(Map.of("id","technical","title","练习查询验证","evidence",proof))));
        reviewStore.apply(run,mapper.valueToTree(result));
    }
    @Test void reviewDecisionIsDurableAndWritesOneEditedTaskOnly() throws Exception {
        var url=finishedReview();
        send(url,Map.of("mode","deepseek"),400);
        assertThat(call(get(url+"/disclosure").header("X-Career-Local","1"),200).toString()).contains("[邮箱已隐藏]").doesNotContain("demo@example.invalid");
        var queued=send(url,Map.of("mode","practice"),202);
        assertThat(send(url,Map.of("mode","practice"),202).path("id")).isEqualTo(queued.path("id"));
        send(url+"/decision",Map.of("expectedRevision",rev(queued),"selected",Map.of()),409);
        var first=reviewStore.claim();
        reviewStore.fail(first,"模拟退出");
        var failed=call(get(url),200);
        assertThat(failed.path("id")).isEqualTo(queued.path("id"));
        send(url+"/retry",Map.of("expectedRevision",rev(failed)),202);
        var restarted=reviewStore.claim();
        assertThat(restarted.id()).isEqualTo(first.id());
        pauseReview(restarted);
        var paused=call(get(url),200);
        assertThat(paused.path("state").asText()).isEqualTo("awaiting_confirmation");
        assertThat(paused.path("tasks").isEmpty()).isTrue();
        send(url+"/retry",Map.of("expectedRevision",rev(paused)),409);
        send(url+"/decision",Map.of("expectedRevision",rev(paused),"selected",Map.of("coverage","不属于报告")),400);
        var chosen=Map.of("technical","我修改后的学习任务");
        var decision=Map.of("expectedRevision",rev(paused),"selected",chosen);
        send(url+"/decision",decision,202);
        var attempting=reviewStore.claim();
        reviewStore.fail(attempting,"模拟确认后网络断开");
        var wait=call(get(url),200);
        assertThat(wait.path("decisionPending").asBoolean()).isTrue();
        assertThat(wait.path("tasks").isEmpty()).isTrue();
        send(url+"/retry",Map.of("expectedRevision",rev(wait)),202);
        var resumed=reviewStore.claim();
        var confirmed=mapper.valueToTree(Map.of("state","completed","selected",chosen));
        reviewStore.apply(resumed,confirmed);
        reviewStore.apply(resumed,confirmed);
        var result=send(url+"/decision",decision,202);
        assertThat(result.path("state").asText()).isEqualTo("completed");
        assertThat(result.path("tasks").size()).isEqualTo(1);
        assertThat(result.path("tasks").get(0).path("title").asText()).isEqualTo("我修改后的学习任务");
        send(url+"/decision",Map.of("expectedRevision",rev(paused),"selected",Map.of()),409);
        var parent=url.substring(0,url.indexOf("/interviews"));
        var interviews=parent+"/interviews";
        var focusList=call(get(interviews+"/focus"),200);
        assertThat(focusList.size()).isEqualTo(1);
        assertThat(focusList.toString()).doesNotContain("用 EXPLAIN","demo@example.invalid");
        var choice=Map.of("reviewId",queued.path("id").asText(),"suggestionId","technical");
        assertThat(send(interviews,Map.of("mode","practice"),201).path("focus").isNull()).isTrue();
        send(root(workbench()),Map.of("mode","practice","focus",choice),400);
        var practice=send(interviews,Map.of("mode","practice","focus",choice),201);
        var focusQuestion=send(interviews+"/"+practice.path("id").asLong()+"/next",Map.of("expectedRevision",rev(practice)),200);
        assertThat(focusQuestion.path("turns").get(0).path("question").asText()).contains("我修改后的学习任务");
        var ai=send(interviews,Map.of("mode","deepseek","focus",choice,"allowProvider",true),201);
        when(gateway.request(eq("/m3/question"),any())).thenAnswer(invocation->{
            var input=mapper.valueToTree(invocation.getArgument(1));
            assertThat(input.path("focus").asText()).isEqualTo("我修改后的学习任务");
            assertThat(input.path("recent").isEmpty()).isTrue();
            assertThat(input.toString()).doesNotContain("用 EXPLAIN","demo@example.invalid");
            return mapper.readTree("{\"question\":\"如何验证耗时下降？\",\"kind\":\"main\",\"modelMode\":\"fixture\",\"modelId\":\"m3\",\"toolUsed\":\"get_jd_requirement\"}");
        });
        var aiQuestion=send(interviews+"/"+ai.path("id").asLong()+"/next",Map.of("expectedRevision",rev(ai)),200);
        assertThat(aiQuestion.path("turns").get(0).path("toolUsed").asText()).isEqualTo("get_jd_requirement");
    }
    @Test void skipAllCreatesNoTasksAndDeleteQueuesCheckpointCleanup() throws Exception {
        var url=finishedReview();
        var queued=send(url,Map.of("mode","practice"),202);
        pauseReview(reviewStore.claim());
        var review=call(get(url),200);
        send(url+"/decision",Map.of("expectedRevision",rev(review),"selected",Map.of()),202);
        reviewStore.apply(reviewStore.claim(),mapper.valueToTree(Map.of("state","completed","selected",Map.of())));
        var done=call(get(url),200);
        assertThat(done.path("state").asText()).isEqualTo("completed");
        assertThat(done.path("tasks").size()).isZero();
        var parent=url.substring(0,url.indexOf("/interviews"));
        mvc.perform(delete(parent).header("X-Career-Local","1")).andExpect(status().isNoContent());
        assertThat(reviewStore.cleanup()).contains(queued.path("id").asText());
        call(get(url),404);
    }

    @Test void finishedWithoutAnyAnswerCannotQueueReview() throws Exception {
        var base=root(workbench());
        var state=send(base,Map.of("mode","practice"),201);
        var session=base+"/"+state.path("id").asLong();
        send(session+"/finish",Map.of("expectedRevision",rev(state)),200);
        send(session+"/review",Map.of("mode","practice"),422);
        send(session+"/review",Map.of("mode","deepseek","allowProvider",true),422);
        mvc.perform(get(session+"/review")).andExpect(status().isNoContent());
        verifyNoInteractions(gateway);
    }
}
