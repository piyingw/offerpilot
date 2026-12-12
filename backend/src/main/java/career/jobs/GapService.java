package career.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import java.time.Instant;
import java.util.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class GapService {
    private final WorkbenchStore workbenches;
    private final ModelGateway gateway;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    GapService(WorkbenchStore workbenches,ModelGateway gateway,ObjectMapper json,JdbcTemplate jdbc){
        this.workbenches=workbenches;this.gateway=gateway;this.json=json;this.jdbc=jdbc;
    }
    record Item(String requirement,String importance,M2Inputs.Fragment jdEvidence,List<M2Inputs.Fragment> resumeEvidence,
                String status,String reason,String suggestion) {}
    record Content(String modelMode,String modelId,List<Item> items) {}
    record Report(long id,String modelMode,String modelId,List<Item> items,Instant createdAt) {}

    Report run(long id,boolean allowProvider,boolean allowJobDisclosure){
        M2Inputs.requireConsent(allowProvider);
        var wb=workbenches.get(id);
        M2Inputs.requireJobPermission(wb,allowJobDisclosure);
        var inputs=M2Inputs.from(wb);
        var output=gateway.request("/m2/gap",Map.of("inputs",inputs,"allowProvider",true));
        var model=M2Inputs.model(output); var list=output.path("items");
        if (!list.isArray() || list.isEmpty() || list.size()>30) throw M2Inputs.bad();
        var valid=new ArrayList<Item>(); var jd=inputs.jd(); var resume=inputs.resume();
        for(var item:list){
            var fragment=jd.get(M2Inputs.field(item,"jdRef",10));
            String importance=M2Inputs.field(item,"importance",20),status=M2Inputs.field(item,"status",20);
            String requirement=M2Inputs.field(item,"requirement",400);
            var evidence=M2Inputs.refs(item.path("resumeRefs"),resume,5);
            if(fragment==null||!fragment.text().contains(requirement)||!Set.of("required","preferred","unspecified").contains(importance)||
                !Set.of("supported","partial","not_found","pending").contains(status)||
                evidence.isEmpty()!=Set.of("not_found","pending").contains(status)) throw M2Inputs.bad();
            valid.add(new Item(requirement,importance,fragment,evidence,status,
                M2Inputs.field(item,"reason",400),M2Inputs.field(item,"suggestion",400)));
        }
        if(valid.stream().allMatch(item->item.status().equals("pending")))throw M2Inputs.bad();
        var content=new Content(model.modelMode(),model.modelId(),valid);
        try {
            long reportId=ResumeStore.insert(jdbc,"insert into gap_report(workbench_id,payload) values(?,?)",id,WorkbenchStore.encode(json,content));
            return jdbc.query("select id,payload,created_at from gap_report where id=?",(r,i)->read(r.getLong(1),r.getString(2),r.getTimestamp(3).toInstant()),reportId)
                .stream().findFirst().orElseThrow(()->new NoSuchElementException("报告不存在"));
        } catch(DataIntegrityViolationException ex){workbenches.get(id);throw ex;}
    }
    List<Report> list(long id){
        workbenches.get(id);
        return jdbc.query("select id,payload,created_at from gap_report where workbench_id=? order by id desc",
            (r,i)->read(r.getLong(1),r.getString(2),r.getTimestamp(3).toInstant()),id);
    }
    private Report read(long id,String payload,Instant created){
        try{var c=json.readValue(payload,Content.class);return new Report(id,c.modelMode(),c.modelId(),c.items(),created);}
        catch(JsonProcessingException ex){throw new IllegalStateException("报告不可读");}
    }
}
