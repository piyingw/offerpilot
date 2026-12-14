package career.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountInterviewContext {
    private final JdbcTemplate db;
    private final AccountStore accounts;
    private final WorkbenchStore workbenches;
    private final ObjectMapper mapper;
    private final Clock clock;
    AccountInterviewContext(JdbcTemplate db, AccountStore accounts, WorkbenchStore workbenches, ObjectMapper mapper,Clock clock){
        this.db=db;this.accounts=accounts;this.workbenches=workbenches;this.mapper=mapper;this.clock=clock;
    }
    record SessionRow(long id,long workbenchId,String jobTitle,String company,long resumeVersionId,String mode,String state,long revision,Instant createdAt,String reviewState) {}
    private static final String OBSERVED="""
        select v.*,b.id as visible_batch_id,b.data_kind,b.source_key,b.snapshot_on from job_observation o
        join job_version v on v.id=o.version_id join import_batch b on o.batch_id=b.id
        """;
    private static final String SAVED="""
        select v.*,b.id as visible_batch_id,b.data_kind,b.source_key,b.snapshot_on,s.id as saved_id,s.user_responsibilities,s.user_requirements
        from account_saved_job s join job_version v on v.id=s.version_id join import_batch b on b.id=s.observed_batch_id
        where s.owner_id=?
        """;
    long owner(String token){return accounts.owner(token);}
    private void lockOwner(long owner){db.queryForObject("select id from user_account where id=? for update",Long.class,owner);}
    private static ResponseStatusException missing(){return new ResponseStatusException(NOT_FOUND,"记录不存在");}
    private static boolean analyzable(JobStore.Job job,String responsibilities,String requirements){
        return (WorkbenchStore.meaningful(job.row().responsibilities())||WorkbenchStore.meaningful(responsibilities))&&
            (WorkbenchStore.meaningful(job.row().requirements())||WorkbenchStore.meaningful(requirements));
    }
    List<JobStore.Job> jobs(String query){
        String text=JobImporter.value(query,"检索词",150,false).toLowerCase(Locale.ROOT);
        String pattern="%"+text.replace("!","!!").replace("%","!%").replace("_","!_")+"%";
        return db.query("""
            select v.*,b.id as visible_batch_id,b.data_kind,b.source_key,b.snapshot_on from job_entry e
            join job_version v on v.id=e.version_id join import_batch b on b.id=e.last_batch_id
            where (v.expires_on is null or v.expires_on>=?) and b.data_kind in ('authorized','simulated')
              and lower(concat(v.title,' ',v.company,' ',v.city,' ',v.requirements)) like ? escape '!'
            order by case when b.data_kind='authorized' then 0 else 1 end,b.snapshot_on desc,v.id desc limit 100
            """,(r,n)->JobStore.job(r),LocalDate.now(clock),pattern);
    }
    private JobStore.Job observed(long version,long batch){return db.query(OBSERVED+" where o.version_id=? and o.batch_id=? and b.data_kind in ('authorized','simulated')",
        (r,n)->JobStore.job(r),version,batch).stream().findFirst().orElseThrow(AccountInterviewContext::missing);}
    private static JobStore.Saved saved(java.sql.ResultSet row,int ignored)throws java.sql.SQLException{
        var job=JobStore.job(row);String responsibilities=row.getString("user_responsibilities"),requirements=row.getString("user_requirements");
        return new JobStore.Saved(row.getLong("saved_id"),job,responsibilities,requirements,analyzable(job,responsibilities,requirements));
    }
    List<JobStore.Saved> saved(long owner){return db.query(SAVED+" order by s.id desc",AccountInterviewContext::saved,owner);}
    private JobStore.Saved savedOne(long owner,long id){return db.query(SAVED+" and s.id=?",AccountInterviewContext::saved,owner,id).stream().findFirst().orElseThrow(AccountInterviewContext::missing);}
    @Transactional public JobStore.Saved save(long owner,long version,long batch){
        lockOwner(owner);observed(version,batch);
        var ids=db.queryForList("select id from account_saved_job where owner_id=? and version_id=? and observed_batch_id=?",Long.class,owner,version,batch);
        long id=ids.isEmpty()?ResumeStore.insert(db,"insert into account_saved_job(owner_id,version_id,observed_batch_id,user_responsibilities,user_requirements) values(?,?,?,'','')",owner,version,batch):ids.getFirst();
        return savedOne(owner,id);
    }
    @Transactional public JobStore.Saved supplement(long owner,long id,String responsibilities,String requirements){
        lockOwner(owner);savedOne(owner,id);
        db.update("update account_saved_job set user_responsibilities=?,user_requirements=? where owner_id=? and id=?",jd(responsibilities),jd(requirements),owner,id);
        return savedOne(owner,id);
    }
    private static String jd(String value){return JobImporter.value(value,"私补 JD",JobImporter.JD_MAX,false);}
    void unsave(long owner,long id){if(db.update("delete from account_saved_job where owner_id=? and id=?",owner,id)==0)throw missing();}
    ResumeStore.History resumes(long owner){
        var rows=db.query("select id,created_at from resume_version where owner_id=? order by id desc",(r,n)->new ResumeStore.Summary(r.getLong(1),r.getTimestamp(2).toInstant()),owner);
        return new ResumeStore.History(rows.isEmpty()?null:rows.getFirst().id(),rows);
    }
    ResumeStore.Version resume(long owner,long id){return db.query("select id,body,created_at from resume_version where owner_id=? and id=?",
        (r,n)->new ResumeStore.Version(r.getLong(1),r.getString(2),r.getTimestamp(3).toInstant()),owner,id).stream().findFirst().orElseThrow(AccountInterviewContext::missing);}
    @Transactional public ResumeStore.Version append(long owner,Long base,String text){
        if(text==null||text.isBlank()||text.indexOf(0)>=0||text.codePointCount(0,text.length())>16000)throw new IllegalArgumentException("简历正文须在 1–16000 字符之间");
        lockOwner(owner);Long latest=db.queryForObject("select max(id) from resume_version where owner_id=?",Long.class,owner);
        if(!Objects.equals(latest,base))throw new ResponseStatusException(CONFLICT,"简历已更新，请重新读取再保存");
        return resume(owner,ResumeStore.insert(db,"insert into resume_version(owner_id,body) values(?,?)",owner,text));
    }
    private static final String PREVIEW_ONLY="""
        delete from workbench where owner_id=? and context_key is not null
          and not exists (select 1 from interview_session s where s.workbench_id=workbench.id)
          and not exists (select 1 from account_interview_preview p where p.workbench_id=workbench.id and p.session_id is not null)
          and not exists (select 1 from gap_report g where g.workbench_id=workbench.id)
          and not exists (select 1 from material_preview m where m.workbench_id=workbench.id)
        """;
    @Transactional public void clearResume(long owner){lockOwner(owner);
        db.update(PREVIEW_ONLY,owner);
        if(db.queryForObject("select count(*) from workbench where owner_id=?",Long.class,owner)>0)throw new ResponseStatusException(CONFLICT,"简历版本已有历史记录，不能清除");
        db.update("delete from resume_version where owner_id=?",owner);
    }
    WorkbenchStore.Detail selection(long owner,Long savedId,Long versionId,Long batchId,long resumeVersionId,String responsibilities,String requirements){
        if((savedId==null && (versionId==null||batchId==null)) || (savedId!=null && (versionId!=null||batchId!=null)))throw new IllegalArgumentException("请选择一个收藏或一个公共岗位版本");
        var version=resume(owner,resumeVersionId);
        JobStore.Saved original=savedId==null?new JobStore.Saved(0,observed(versionId,batchId),"","",false):savedOne(owner,savedId);
        String duties=responsibilities==null?original.userResponsibilities():jd(responsibilities),skills=requirements==null?original.userRequirements():jd(requirements);
        if(!analyzable(original.job(),duties,skills))throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"岗位缺少有效职责或任职要求，请先补全 JD");
        return new WorkbenchStore.Detail(0,new JobStore.Saved(original.id(),original.job(),duties,skills,true),version,clock.instant());
    }
    @Transactional public WorkbenchStore.Detail freeze(long owner,WorkbenchStore.Detail detail){
        lockOwner(owner);var version=resume(owner,detail.resume().id());var saved=detail.jobSnapshot();var job=saved.job().row();
        db.update(PREVIEW_ONLY+" and not exists (select 1 from account_interview_preview p where p.workbench_id=workbench.id and p.expires_at>?)",owner,clock.millis());
        String json=WorkbenchStore.encode(mapper,saved),key;
        try {key=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest((version.id()+":"+json).getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException ex){throw new IllegalStateException(ex);}
        var existing=db.queryForList("select id from workbench where owner_id=? and context_key=?",Long.class,owner,key);
        long id=existing.isEmpty()?ResumeStore.insert(db,"insert into workbench(owner_id,context_key,resume_version_id,saved_reference,job_title,company,job_snapshot) values(?,?,?,?,?,?,?)",
            owner,key,version.id(),saved.id(),job.title(),job.company(),json):existing.getFirst();
        return workbenches.get(id);
    }
    WorkbenchStore.Detail ownedWorkbench(long owner,long wb){
        if(db.queryForList("select id from workbench where id=? and owner_id=?",Long.class,wb,owner).isEmpty())throw missing();
        return workbenches.get(wb);
    }
    // Preparation snapshots have a NULL context_key. Interview snapshots use a non-null hash.
    private static final String PREP = " from workbench where owner_id=? and context_key is null";
    long preparationId(long owner,long id){return db.queryForList("select id"+PREP+" and id=?",Long.class,owner,id).stream().findFirst().orElseThrow(AccountInterviewContext::missing);}
    List<WorkbenchStore.Summary> preparations(long owner){return db.query("select id,resume_version_id,saved_reference,job_title,company,created_at"+PREP+" order by id desc",
        (r,i)->new WorkbenchStore.Summary(r.getLong(1),r.getLong(2),r.getLong(3),r.getString(4),r.getString(5),r.getTimestamp(6).toInstant()),owner);}
    @Transactional public WorkbenchStore.Detail prepare(long owner,long savedId,long resumeId){
        lockOwner(owner);var selected=selection(owner,savedId,null,null,resumeId,null,null);var saved=selected.jobSnapshot();var job=saved.job().row();
        long id=ResumeStore.insert(db,"insert into workbench(owner_id,resume_version_id,saved_reference,job_title,company,job_snapshot) values(?,?,?,?,?,?)",owner,resumeId,saved.id(),job.title(),job.company(),WorkbenchStore.encode(mapper,saved));
        return workbenches.get(id);
    }
    record LearningTask(long sessionId,String suggestionId,String title,String jobTitle,int turnNo){}
    List<LearningTask> tasks(long owner){return db.query("""
        select s.id,t.suggestion_id,t.title,w.job_title,t.turn_no from interview_learning_task t
        join interview_review r on r.id=t.review_id join interview_session s on s.id=r.session_id
        join workbench w on w.id=s.workbench_id where w.owner_id=? order by s.id desc,t.suggestion_id
        """,(r,i)->new LearningTask(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getInt(5)),owner);}
    long workbenchForSession(long owner,long id){return db.queryForList("select s.workbench_id from interview_session s join workbench w on w.id=s.workbench_id where s.id=? and w.owner_id=?",Long.class,id,owner)
        .stream().findFirst().orElseThrow(AccountInterviewContext::missing);}
    List<SessionRow> list(long owner,String bucket){
        String clause=switch(bucket==null?"all":bucket){case "active"->" and s.state<>'finished'";case "finished"->" and s.state='finished'";case "all"->"";default->throw new IllegalArgumentException("未知的面试状态筛选");};
        return db.query("""
            select s.id,s.workbench_id,w.job_title,w.company,w.resume_version_id,s.mode,s.state,s.revision,s.created_at,r.state
            from interview_session s join workbench w on w.id=s.workbench_id left join interview_review r on r.session_id=s.id where w.owner_id=?
            """+clause+" order by s.id desc",(r,n)->new SessionRow(r.getLong(1),r.getLong(2),r.getString(3),r.getString(4),r.getLong(5),r.getString(6),r.getString(7),r.getLong(8),r.getTimestamp(9).toInstant(),r.getString(10)),owner);
    }
}
