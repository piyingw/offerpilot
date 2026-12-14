package career.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
class InterviewReviewStore {
    static final Set<String> DIMENSIONS=Set.of("technical","expression","coverage");
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    @org.springframework.beans.factory.annotation.Value("${career.account-mode:false}") private boolean accountMode;
    InterviewReviewStore(JdbcTemplate jdbc,ObjectMapper json){this.jdbc=jdbc;this.json=json;}
    record Row(String id,long session,String mode,int graphVersion,String state,long revision,JsonNode snapshot,JsonNode progress,JsonNode decision,String error,String token) {}
    record Task(String id,String title,int turn,String quote) {}
    record View(String id,String mode,String state,long revision,JsonNode progress,String error,List<Task> tasks,boolean decisionPending) {}
    record Answer(int number,String question,String answer) {}
    record JD(String id,String text) {}
    record Snapshot(String mode,List<Answer> answers,List<JD> jd) {}

    private JsonNode parse(String text){
        if(text==null)return null;
        try{return json.readTree(text);}catch(Exception e){throw new IllegalStateException("复盘记录不可读");}
    }
    private Row row(ResultSet r,int ignored)throws SQLException{
        return new Row(r.getString("id"),r.getLong("session_id"),r.getString("mode"),r.getInt("graph_version"),r.getString("state"),r.getLong("revision"),
            parse(r.getString("snapshot")),parse(r.getString("progress")),parse(r.getString("decision")),r.getString("error_text"),r.getString("attempt_token"));
    }
    private Row byId(String id){return jdbc.query("select * from interview_review where id=?",this::row,id).stream().findFirst().orElse(null);}
    Row forSession(long wb,long session){
        return jdbc.query("select r.* from interview_review r join interview_session s on s.id=r.session_id where s.id=? and s.workbench_id=?",this::row,session,wb)
            .stream().findFirst().orElse(null);
    }
    private Row lock(long wb,long session){
        return jdbc.query("select r.* from interview_review r join interview_session s on s.id=r.session_id where s.id=? and s.workbench_id=? for update",this::row,session,wb)
            .stream().findFirst().orElseThrow(()->new NoSuchElementException("复盘不存在"));
    }
    View view(Row row){
        var tasks="completed".equals(row.state())?jdbc.query("select suggestion_id,title,turn_no,quote from interview_learning_task where review_id=? order by suggestion_id",
            (r,i)->new Task(r.getString(1),r.getString(2),r.getInt(3),r.getString(4)),row.id()):List.<Task>of();
        return new View(row.id(),row.mode(),row.state(),row.revision(),row.progress(),row.error(),tasks,row.decision()!=null&&!"completed".equals(row.state()));
    }
    @Transactional
    public View start(long wb,long session,Snapshot snapshot){
        var current=jdbc.query("select state from interview_session where id=? and workbench_id=? for update",(r,i)->r.getString(1),session,wb)
            .stream().findFirst().orElseThrow(()->new NoSuchElementException("面试会话不存在"));
        if(!InterviewStore.FINISHED.equals(current))throw stateConflict();
        var found=forSession(wb,session);
        if(found!=null){if(!found.mode().equals(snapshot.mode()))throw stateConflict();return view(found);}
        String id=UUID.randomUUID().toString();
        jdbc.update("insert into interview_review(id,session_id,mode,graph_version,state,snapshot) values(?,?,?,1,'queued',?)",id,session,snapshot.mode(),WorkbenchStore.encode(json,snapshot));
        return view(byId(id));
    }
    @Transactional
    public View retry(long wb,long session,Long revision){
        var row=lock(wb,session);
        requireRevision(row,revision);
        if(!"recoverable".equals(row.state()))throw stateConflict();
        jdbc.update("update interview_review set state='queued',error_text=null,revision=revision+1 where id=?",row.id());
        return view(byId(row.id()));
    }
    @Transactional
    public View decide(long wb,long session,Long revision,Map<String,String> selected){
        var row=lock(wb,session);
        if(selected==null||selected.size()>3||!DIMENSIONS.containsAll(selected.keySet()))throw new IllegalArgumentException("学习任务选择无效。");
        var canonical=new TreeMap<String,String>();
        selected.forEach((id,title)->{
            if(title==null||title.isBlank()||title.strip().length()>180)throw new IllegalArgumentException("任务名称需为 1–180 字。");
            canonical.put(id,title.strip());
        });
        JsonNode desired=json.valueToTree(canonical);
        if(row.decision()!=null){if(!row.decision().equals(desired))throw stateConflict();return view(row);}
        requireRevision(row,revision);
        if(!"awaiting_confirmation".equals(row.state()))throw stateConflict();
        for(var id:canonical.keySet()) suggestion(row.progress(),id);
        jdbc.update("update interview_review set decision=?,state='queued',revision=revision+1 where id=?",WorkbenchStore.encode(json,canonical),row.id());
        return view(byId(row.id()));
    }
    private JsonNode suggestion(JsonNode progress,String id){
        if(progress!=null)for(var task:progress.path("report").path("suggestions"))if(id.equals(task.path("id").asText()))return task;
        throw new IllegalArgumentException("学习建议不属于本场复盘。");
    }
    private void requireRevision(Row row,Long expected){
        if(expected==null||expected<0)throw new IllegalArgumentException("缺少复盘进度版本。");
        if(row.revision()!=expected)throw stateConflict();
    }
    private ResponseStatusException stateConflict(){return new ResponseStatusException(CONFLICT,"复盘状态已变更，请刷新后继续。");}

    @Transactional
    public Row claim(){
        var now=Instant.now();
        String eligible=" and session_id in (select s.id from interview_session s join workbench w on w.id=s.workbench_id where w.owner_id is "+(accountMode?"not null":"null")+")";
        jdbc.update("update interview_review set state='recoverable',revision=revision+1,attempt_token=null,lease_until=null,error_text=? where state='running' and lease_until<?"+eligible,
            "上次运行未正常结束。可以从同一检查点重试。",Timestamp.from(now));
        var queued=jdbc.query("select * from interview_review where state='queued'"+eligible+" order by created_at,id limit 1",this::row);
        if(queued.isEmpty())return null;
        var id=queued.getFirst().id();
        var token=UUID.randomUUID().toString();
        int claimed=jdbc.update("update interview_review set state='running',revision=revision+1,attempt_token=?,lease_until=? where id=? and state='queued'",
            token,Timestamp.from(now.plusSeconds(80)),id);
        return claimed==1?byId(id):null;
    }
    @Transactional
    public void fail(Row attempt,String error){
        jdbc.update("update interview_review set state='recoverable',revision=revision+1,attempt_token=null,lease_until=null,error_text=? where id=? and state='running' and attempt_token=?",
            error,attempt.id(),attempt.token());
    }
    @Transactional
    public void apply(Row attempt,JsonNode result){
        var row=jdbc.query("select * from interview_review where id=? for update",this::row,attempt.id()).stream().findFirst().orElse(null);
        if(row==null||!"running".equals(row.state())||!Objects.equals(row.token(),attempt.token()))return;
        var state=result.path("state").asText();
        var error=(String)null;
        if("recoverable".equals(state)&&row.decision()==null){
            error=result.path("error").asText("复盘尚未完成，请重试。");
            if(error.length()>250)error="复盘尚未完成，请重试。";
        }else if("awaiting_confirmation".equals(state)&&row.decision()==null){
            validateReport(row.snapshot(),result);
        }else if("completed".equals(state)&&row.decision()!=null&&row.decision().equals(result.path("selected"))){
            // Use the already persisted, validated report, not mutable response data.
            for(var entry:row.decision().properties()){
                var evidence=suggestion(row.progress(),entry.getKey()).path("evidence");
                jdbc.update("insert into interview_learning_task(review_id,suggestion_id,title,turn_no,quote) values(?,?,?,?,?)",
                    row.id(),entry.getKey(),entry.getValue().asText(),evidence.path("number").asInt(),evidence.path("quote").asText());
            }
            result=row.progress();
        }else throw new IllegalStateException("非法的复盘 Agent 状态");
        jdbc.update("update interview_review set state=?,progress=?,error_text=?,revision=revision+1,attempt_token=null,lease_until=null where id=?",
            state,WorkbenchStore.encode(json,result),error,row.id());
    }
    private void validateReport(JsonNode input,JsonNode result){
        var report=result.path("report");
        var branches=report.path("branches");
        if(!branches.isObject()||!DIMENSIONS.equals(asKeys(branches))||!report.path("suggestions").isArray())throw M2Inputs.bad();
        var answers=new HashMap<Integer,String>();
        for(var item:input.path("answers"))answers.put(item.path("number").asInt(),item.path("answer").asText());
        for(var branch:branches){
            M2Inputs.field(branch,"summary",1200);
            if(!branch.path("evidence").isArray()||branch.path("evidence").size()>4)throw M2Inputs.bad();
            for(var evidence:branch.path("evidence"))validateEvidence(evidence,answers);
        }
        Set<String> used=new HashSet<>();
        for(var item:report.path("suggestions")){
            var id=M2Inputs.field(item,"id",24);
            if(!DIMENSIONS.contains(id)||!used.add(id))throw M2Inputs.bad();
            M2Inputs.field(item,"title",180);
            validateEvidence(item.path("evidence"),answers);
            boolean present=false;
            for(var evidence:branches.path(id).path("evidence"))if(evidence.equals(item.path("evidence")))present=true;
            if(!present)throw M2Inputs.bad();
        }
    }
    private Set<String> asKeys(JsonNode object){Set<String> keys=new HashSet<>();object.fieldNames().forEachRemaining(keys::add);return keys;}
    private void validateEvidence(JsonNode evidence,Map<Integer,String> answers){
        var quote=M2Inputs.field(evidence,"quote",200);
        if(!answers.getOrDefault(evidence.path("number").asInt(),"").contains(quote))throw M2Inputs.bad();
        M2Inputs.field(evidence,"comment",1200);
    }
    List<String> cleanup(){return accountMode?List.of():jdbc.queryForList("select review_id from interview_review_gc order by review_id limit 4",String.class);}
    void cleared(String id){jdbc.update("delete from interview_review_gc where review_id=?",id);}
}
