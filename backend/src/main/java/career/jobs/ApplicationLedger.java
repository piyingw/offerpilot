package career.jobs;

import java.sql.*;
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
class ApplicationLedger {
    private static final Set<String> STAGES=Set.of("preparing","applied","assessment","interview","offer","rejected","closed");
    private final JdbcTemplate db; private final Clock clock;
    ApplicationLedger(JdbcTemplate db,Clock clock){this.db=db;this.clock=clock;}
    record Create(String company,String title,Long savedJobId,Long materialId,LocalDate followUpOn,String note){}
    record Edit(Long revision,String company,String title,LocalDate followUpOn,String note,String materialAction,Long materialId){}
    record Move(Long revision,String stage,String note){}
    record Row(long id,Long savedJobId,String company,String title,String stage,LocalDate followUpOn,String note,Long materialId,Instant materialCapturedAt,long revision,Instant createdAt,Instant updatedAt){}
    record Detail(Row application,List<Event> history,String materialText){}
    record Event(long id,String fromStage,String toStage,String note,Instant happenedAt){}
    record MaterialOption(long id,String jobTitle,String company,Instant createdAt){}
    private record Snapshot(long id,String text){}
    private record Job(String title,String company,String kind){}
    private static final String COLUMNS="id,saved_job_id,company,job_title,stage,follow_up_on,note,material_source_id,material_captured_at,revision,created_at,updated_at";
    private static final String MATERIAL_FROM=" from saved_material m join material_preview p on p.token=m.preview_token join workbench w on w.id=p.workbench_id where w.owner_id=?";
    private static final String BASE=" from account_application where owner_id=?";
    private static ResponseStatusException missing(){return new ResponseStatusException(NOT_FOUND,"申请记录或所选关联资料不存在");}
    private static String field(String value,String label,int max,boolean required){return JobImporter.value(value,label,max,required);}
    private static LocalDate date(LocalDate value){if(value!=null&&(value.getYear()<1900||value.getYear()>9999))throw new IllegalArgumentException("跟进日期无效");return value;}
    private static Row row(ResultSet r,int n)throws SQLException{var time=r.getTimestamp("material_captured_at");return new Row(r.getLong("id"),r.getObject("saved_job_id",Long.class),r.getString("company"),r.getString("job_title"),r.getString("stage"),r.getObject("follow_up_on",LocalDate.class),r.getString("note"),r.getObject("material_source_id",Long.class),time==null?null:time.toInstant(),r.getLong("revision"),r.getTimestamp("created_at").toInstant(),r.getTimestamp("updated_at").toInstant());}
    List<Row> list(long owner){return db.query("select "+COLUMNS+BASE+" order by updated_at desc,id desc",ApplicationLedger::row,owner);}
    @Transactional(readOnly=true) public Detail detail(long owner,long id){
        var row=one(owner,id,false);var events=db.query("select e.id,e.from_stage,e.to_stage,e.note,e.happened_at from application_stage_event e join account_application a on e.application_id=a.id where a.owner_id=? and a.id=? order by e.id desc",(r,n)->new Event(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getTimestamp(5).toInstant()),owner,id);
        String text=row.materialId()==null?null:db.queryForObject("select material_snapshot"+BASE+" and id=?",String.class,owner,id);
        return new Detail(row,events,text);
    }
    List<MaterialOption> options(long owner){return db.query("select m.id,w.job_title,w.company,m.created_at"+MATERIAL_FROM+" order by m.id desc",(r,n)->new MaterialOption(r.getLong(1),r.getString(2),r.getString(3),r.getTimestamp(4).toInstant()),owner);}
    private Snapshot capture(long owner,long id){return db.query("select m.id,m.current_text"+MATERIAL_FROM+" and m.id=?",(r,n)->new Snapshot(r.getLong(1),r.getString(2)),owner,id).stream().findFirst().orElseThrow(ApplicationLedger::missing);}
    private Row one(long owner,long id,boolean lock){return db.query("select "+COLUMNS+BASE+" and id=?"+(lock?" for update":""),ApplicationLedger::row,owner,id).stream().findFirst().orElseThrow(ApplicationLedger::missing);}
    private Row lock(long owner,long id,Long revision){var row=one(owner,id,true);if(revision==null||revision<0)throw new IllegalArgumentException("需要当前记录版本");if(row.revision()!=revision)throw new ResponseStatusException(CONFLICT,"此记录已更新，请重新读取后再提交");return row;}
    @Transactional public Detail create(long owner,Create input){
        String title=input.title(),company=input.company();
        if(input.savedJobId()!=null){var job=db.query("select v.title,v.company,b.data_kind from account_saved_job s join job_version v on v.id=s.version_id join import_batch b on b.id=s.observed_batch_id where s.owner_id=? and s.id=? for update",(r,n)->new Job(r.getString(1),r.getString(2),r.getString(3)),owner,input.savedJobId()).stream().findFirst().orElseThrow(ApplicationLedger::missing);
            if(!"authorized".equals(job.kind()))throw new IllegalArgumentException("模拟岗位不能登记为真实申请");title=job.title();company=job.company();}
        var m=input.materialId()==null?null:capture(owner,input.materialId());var now=Timestamp.from(clock.instant());
        long id=ResumeStore.insert(db,"insert into account_application(owner_id,saved_job_id,company,job_title,stage,follow_up_on,note,material_source_id,material_snapshot,material_captured_at,created_at,updated_at) values(?,?,?,?,'preparing',?,?,?,?,?,?,?)",owner,input.savedJobId(),field(company,"公司",200,true),field(title,"岗位",240,true),date(input.followUpOn()),field(input.note(),"备注",2000,false),m==null?null:m.id(),m==null?null:m.text(),m==null?null:now,now,now);
        addEvent(id,null,"preparing","手动建立申请记录",now);return detail(owner,id);
    }
    @Transactional public Detail edit(long owner,long id,Edit input){
        lock(owner,id,input.revision());var now=Timestamp.from(clock.instant());String action=input.materialAction()==null?"keep":input.materialAction();
        if(action.equals("replace")&&input.materialId()!=null){var m=capture(owner,input.materialId());db.update("update account_application set material_source_id=?,material_snapshot=?,material_captured_at=? where owner_id=? and id=?",m.id(),m.text(),now,owner,id);}
        else if(action.equals("remove")&&input.materialId()==null)db.update("update account_application set material_source_id=null,material_snapshot=null,material_captured_at=null where owner_id=? and id=?",owner,id);
        else if(!action.equals("keep")||input.materialId()!=null)throw new IllegalArgumentException("材料版本操作无效");
        db.update("update account_application set company=?,job_title=?,follow_up_on=?,note=?,updated_at=?,revision=revision+1 where owner_id=? and id=?",field(input.company(),"公司",200,true),field(input.title(),"岗位",240,true),date(input.followUpOn()),field(input.note(),"备注",2000,false),now,owner,id);return detail(owner,id);
    }
    private void addEvent(long id,String from,String to,String note,Timestamp now){db.update("insert into application_stage_event(application_id,from_stage,to_stage,note,happened_at) values(?,?,?,?,?)",id,from,to,note,now);}
    @Transactional public Detail move(long owner,long id,Move input){var row=lock(owner,id,input.revision());String stage=input.stage();if(stage==null||!STAGES.contains(stage)||stage.equals(row.stage()))throw new IllegalArgumentException("请选择不同且有效的申请阶段");var now=Timestamp.from(clock.instant());
        db.update("update account_application set stage=?,updated_at=?,revision=revision+1 where owner_id=? and id=?",stage,now,owner,id);addEvent(id,row.stage(),stage,field(input.note(),"变更说明",1000,false),now);return detail(owner,id);}
    @Transactional public void remove(long owner,long id,long revision){lock(owner,id,revision);db.update("delete from account_application where owner_id=? and id=?",owner,id);}
}
