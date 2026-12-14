package career.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class GrowthPlans {
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Clock clock;
    GrowthPlans(JdbcTemplate db,ObjectMapper json,Clock clock){this.db=db;this.json=json;this.clock=clock;}
    record Input(String skill,String title,String priority,String status,LocalDate dueDate,String note,List<String> sourceKeys,Long revision){}
    record Source(String key,String kind,String title,String jobTitle,String company,String evidence,Long sessionId,Long reportId,long workbenchId,Integer turnNo){}
    record Plan(long id,String skill,String title,String priority,String status,LocalDate dueDate,String note,long revision,Instant updatedAt,Instant completedAt,List<Source> sources){}
    private static ResponseStatusException missing(){return new ResponseStatusException(NOT_FOUND,"记录或来源不存在");}
    private static ResponseStatusException conflict(){return new ResponseStatusException(CONFLICT,"记录已更改，请重新读取后再保存");}
    private void lockOwner(long owner){db.queryForObject("select id from user_account where id=? for update",Long.class,owner);}
    static String text(String raw,String name,int max,boolean required){String s=raw==null?"":raw.strip();if(s.length()>max||(required&&s.isEmpty())||s.indexOf('\0')>=0)throw new IllegalArgumentException(name+"长度或格式不正确");return s;}
    private static String allowed(String s,String fallback,Set<String> options){if(s==null)return fallback;if(!options.contains(s))throw new IllegalArgumentException("未知的优先级或状态");return s;}
    // Suggested practice is sourced from actual confirmed review rows or stored report items, never client-supplied text.
    List<Source> sources(long owner){
        var out=new ArrayList<>(db.query("""
            select s.id,t.suggestion_id,t.title,w.job_title,w.company,t.quote,w.id,t.turn_no
            from interview_learning_task t join interview_review r on r.id=t.review_id
            join interview_session s on s.id=r.session_id join workbench w on w.id=s.workbench_id
            where w.owner_id=? and r.state='completed' order by s.id desc,t.suggestion_id
            """,(r,i)->new Source("review:"+r.getLong(1)+":"+r.getString(2),"review",r.getString(3),r.getString(4),r.getString(5),r.getString(6),r.getLong(1),null,r.getLong(7),r.getInt(8)),owner));
        db.query("select g.id,w.id,w.job_title,w.company,g.payload from gap_report g join workbench w on g.workbench_id=w.id where w.owner_id=? and w.context_key is null order by g.id desc",r->{
            try{
                var items=json.readTree(r.getString(5)).path("items");for(int i=0;i<items.size();i++){
                    var item=items.get(i);if(!Set.of("partial","not_found","pending").contains(item.path("status").asText()))continue;
                    out.add(new Source("gap:"+r.getLong(1)+":"+i,"gap",item.path("suggestion").asText(),r.getString(3),r.getString(4),item.path("jdEvidence").path("text").asText(),null,r.getLong(1),r.getLong(2),null));
                }
            }catch(JsonProcessingException e){throw new IllegalStateException("岗位报告不可读",e);}
        },owner);return out;
    }
    private Source decode(String snapshot){try{return json.readValue(snapshot,Source.class);}catch(JsonProcessingException e){throw new IllegalStateException("成长来源快照不可读",e);}}
    private List<Plan> read(long owner,Long id){
        Map<Long,List<Source>> grouped=new HashMap<>();
        Object[] params=id==null?new Object[]{owner}:new Object[]{owner,id};
        db.query("select plan_id,snapshot from growth_plan_source where owner_id=?"+(id==null?"":" and plan_id=?")+" order by plan_id,position_no",r->{grouped.computeIfAbsent(r.getLong(1),k->new ArrayList<>()).add(decode(r.getString(2)));},params);
        return db.query("select * from growth_plan where owner_id=?"+(id==null?"":" and id=?")+" order by id desc",(r,i)->{
            var completed=r.getTimestamp("completed_at");long row=r.getLong("id");return new Plan(row,r.getString("skill"),r.getString("title"),r.getString("priority"),r.getString("status"),r.getObject("due_date",LocalDate.class),r.getString("note"),r.getLong("revision"),r.getTimestamp("updated_at").toInstant(),completed==null?null:completed.toInstant(),grouped.getOrDefault(row,List.of()));
        },params);
    }
    @Transactional(readOnly=true) public List<Plan> list(long owner){return read(owner,null);}
    private Plan one(long owner,long id){return read(owner,id).stream().findFirst().orElseThrow(GrowthPlans::missing);}
    private static void revision(Plan old,Long version){if(version==null)throw new IllegalArgumentException("需要提供当前版本号");if(version!=old.revision())throw conflict();}
    @Transactional public Plan save(long owner,Long id,Input input){
        lockOwner(owner);Plan old=id==null?null:one(owner,id);if(old!=null)revision(old,input.revision());
        String skill=text(input.skill(),"技能",80,true),title=text(input.title(),"任务名称",180,true),note=text(input.note(),"练习记录",2000,false);
        String priority=allowed(input.priority(),"normal",Set.of("low","normal","high")),status=allowed(input.status(),"todo",Set.of("todo","doing","done"));
        LocalDate due=input.dueDate();if(due!=null&&(due.getYear()<1000||due.getYear()>9999))throw new IllegalArgumentException("截止日期超出范围");
        List<Source> prior=old==null?List.of():old.sources();List<String> keys=input.sourceKeys()==null?prior.stream().map(Source::key).toList():input.sourceKeys();
        if(keys.size()>20||keys.stream().anyMatch(k->k==null||k.isEmpty()||k.length()>80)||new HashSet<>(keys).size()!=keys.size())throw new IllegalArgumentException("来源列表无效或超过20项");
        Map<String,Source> available=new HashMap<>();for(var s:prior)available.put(s.key(),s);
        if(keys.stream().anyMatch(k->!available.containsKey(k)))for(var s:sources(owner))available.putIfAbsent(s.key(),s);
        for(var key:keys){if(!available.containsKey(key))throw missing();Long used=db.query("select plan_id from growth_plan_source where owner_id=? and source_key=?",(r,i)->r.getLong(1),owner,key).stream().findFirst().orElse(null);if(used!=null&&!Objects.equals(id,used))throw new ResponseStatusException(CONFLICT,"此来源已加入其他任务，未覆盖原计划");}
        Instant now=clock.instant();Timestamp at=Timestamp.from(now),complete=status.equals("done")?Timestamp.from(old!=null&&old.completedAt()!=null?old.completedAt():now):null;
        if(old==null)id=ResumeStore.insert(db,"insert into growth_plan(owner_id,skill,title,priority,status,due_date,note,revision,updated_at,completed_at) values(?,?,?,?,?,?,?,0,?,?)",owner,skill,title,priority,status,due,note,at,complete);
        else{if(db.update("update growth_plan set skill=?,title=?,priority=?,status=?,due_date=?,note=?,revision=revision+1,updated_at=?,completed_at=? where owner_id=? and id=? and revision=?",skill,title,priority,status,due,note,at,complete,owner,id,old.revision())!=1)throw conflict();db.update("delete from growth_plan_source where owner_id=? and plan_id=?",owner,id);}
        int position=0;for(String k:keys)db.update("insert into growth_plan_source(owner_id,plan_id,source_key,position_no,snapshot) values(?,?,?,?,?)",owner,id,k,position++,WorkbenchStore.encode(json,available.get(k)));
        return one(owner,id);
    }
    @Transactional public void delete(long owner,long id,long version){lockOwner(owner);revision(one(owner,id),version);db.update("delete from growth_plan where owner_id=? and id=?",owner,id);}
}
