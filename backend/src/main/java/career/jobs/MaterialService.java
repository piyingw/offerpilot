package career.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
class MaterialService {
    private final WorkbenchStore workbenches;
    private final ModelGateway gateway;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final Clock clock;
    MaterialService(WorkbenchStore workbenches,ModelGateway gateway,ObjectMapper json,JdbcTemplate jdbc,Clock clock){
        this.workbenches=workbenches;this.gateway=gateway;this.json=json;this.jdbc=jdbc;this.clock=clock;
    }
    record Preview(String previewId,String kind,String generatedText,List<M2Inputs.Fragment> evidence,
                   List<M2Inputs.Fragment> missing,String modelMode,String modelId) {}
    record Saved(long id,String kind,String generatedText,String text,boolean userEdited,List<M2Inputs.Fragment> evidence,
                 List<M2Inputs.Fragment> missing,String modelMode,String modelId,Instant createdAt) {}
    private record Locked(String payload,Instant expiresAt,boolean consumed) {}
    private record Accepted(Saved saved,String firstText) {}

    Preview preview(long id,String kind,boolean allowProvider,boolean allowJobDisclosure){
        M2Inputs.requireConsent(allowProvider);
        if(kind==null||!Set.of("resume_bullets","cover_letter").contains(kind))throw new IllegalArgumentException("未知材料类型");
        var workbench=workbenches.get(id);
        M2Inputs.requireJobPermission(workbench,allowJobDisclosure);
        var inputs=M2Inputs.from(workbench);
        var reply=gateway.request("/m2/material",Map.of("inputs",inputs,"kind",kind,"allowProvider",true));
        var model=M2Inputs.model(reply);
        var refs=M2Inputs.refs(reply.path("resumeRefs"),inputs.resume(),6);
        var missing=M2Inputs.refs(reply.path("missingJdRefs"),inputs.jd(),6);
        var lines=refs.stream().map(f->"• "+f.text()).collect(Collectors.joining("\n"));
        var row=workbench.jobSnapshot().job().row();
        if (lines.isEmpty()) lines="[待补：请添加与岗位相关的真实简历经历]";
        String generated=kind.equals("resume_bullets")?lines:
            "您好！\n\n我希望申请贵公司的「"+row.title()+"」岗位。以下是我的相关信息：\n\n"+lines+
            "\n\n感谢您阅读，希望有机会进一步交流。";
        if (generated.codePointCount(0,generated.length())>24000) throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"所选原文过长，请缩短原始简历后重试。");
        var out=new Preview(UUID.randomUUID().toString(),kind,generated,refs,missing,model.modelMode(),model.modelId());
        var now=clock.instant();
        try{jdbc.update("insert into material_preview(token,workbench_id,payload,expires_at) values(?,?,?,?)",
            out.previewId(),id,WorkbenchStore.encode(json,out),Timestamp.from(now.plus(24,ChronoUnit.HOURS)));}
        catch(DataIntegrityViolationException ex){workbenches.get(id);throw ex;}
        return out;
    }

    @Scheduled(initialDelay=300_000,fixedDelay=300_000)
    void purgeExpired(){
        jdbc.update("delete from material_preview where consumed=false and expires_at<=?",Timestamp.from(clock.instant()));
    }
    void discard(long wb,String token){
        requireToken(token);
        jdbc.update("delete from material_preview where token=? and workbench_id=? and consumed=false",token,wb);
    }
    private void requireToken(String token){
        if(token==null||!token.matches("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}"))throw new IllegalArgumentException("缺少有效预览编号");
    }

    @Transactional
    public Saved confirm(long wb,String token,String text){
        requireToken(token);
        text=materialText(text);
        var preview=jdbc.query("select payload,expires_at,consumed from material_preview where token=? and workbench_id=? for update",
            (r,i)->new Locked(r.getString(1),r.getTimestamp(2).toInstant(),r.getBoolean(3)),token,wb).stream().findFirst()
            .orElseThrow(()->new NoSuchElementException("此工作台的材料预览不存在或已过期"));
        if(preview.consumed()){
            var original=select(wb," and p.token=?",token).stream().findFirst();
            if(original.isPresent()&&original.get().firstText().equals(text))return original.get().saved();
            throw new ResponseStatusException(CONFLICT,"预览已确认过，请编辑已有材料或重新生成。");
        }
        if(!preview.expiresAt().isAfter(clock.instant()))throw new ResponseStatusException(GONE,"材料预览已过期，请重新生成。");
        long id=ResumeStore.insert(jdbc,"insert into saved_material(preview_token,accepted_text,current_text) values(?,?,?)",token,text,text);
        jdbc.update("update material_preview set consumed=true where token=?",token);
        return one(wb,id);
    }
    List<Saved> list(long wb){workbenches.get(wb);return select(wb,"").stream().map(Accepted::saved).toList();}
    @Transactional
    public Saved update(long wb,long id,String text){
        text=materialText(text);
        var belongs=jdbc.query("select s.id from saved_material s join material_preview p on s.preview_token=p.token where p.workbench_id=? and s.id=? for update",
            (r,i)->r.getLong(1),wb,id);
        if(belongs.isEmpty())throw new NoSuchElementException("材料不存在");
        jdbc.update("update saved_material set current_text=? where id=?",text,id);return one(wb,id);
    }
    @Transactional
    public void delete(long wb,long id){
        var tokens=jdbc.query("select p.token from material_preview p join saved_material s on s.preview_token=p.token where p.workbench_id=? and s.id=? for update",
            (r,i)->r.getString(1),wb,id);
        if(tokens.isEmpty())return;
        jdbc.update("delete from saved_material where id=?",id);
        jdbc.update("update material_preview set payload='{}' where token=?",tokens.getFirst());
    }
    private String materialText(String text){return JobImporter.value(text,"材料内容",24000,true);}
    private Saved one(long wb,long id){return select(wb," and s.id=?",id).stream().map(Accepted::saved).findFirst()
        .orElseThrow(()->new NoSuchElementException("材料不存在"));}
    private List<Accepted> select(long wb,String where,Object... params){
        var args=new ArrayList<Object>(); args.add(wb);args.addAll(Arrays.asList(params));
        return jdbc.query("""
            select s.id,p.payload,s.accepted_text,s.current_text,s.created_at from saved_material s
            join material_preview p on s.preview_token=p.token where p.workbench_id=?
            """ +where+" order by s.id desc",(r,i)->{
            Preview p=decode(r.getString(2));String current=r.getString(4);
            return new Accepted(new Saved(r.getLong(1),p.kind(),p.generatedText(),current,!current.equals(p.generatedText()),p.evidence(),p.missing(),
                p.modelMode(),p.modelId(),r.getTimestamp(5).toInstant()),r.getString(3));
        },args.toArray());
    }
    private Preview decode(String payload){
        try{return json.readValue(payload,Preview.class);}
        catch(JsonProcessingException ex){throw new IllegalStateException("材料预览不可读");}
    }
}
