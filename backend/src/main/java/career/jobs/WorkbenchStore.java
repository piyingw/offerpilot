package career.jobs;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.UNPROCESSABLE_ENTITY;

@Service
class WorkbenchStore {
    private final JdbcTemplate jdbc;
    private final JobStore jobs;
    private final ResumeStore resumes;
    private final ObjectMapper mapper;
    WorkbenchStore(JdbcTemplate jdbc,JobStore jobs,ResumeStore resumes,ObjectMapper mapper) {
        this.jdbc=jdbc; this.jobs=jobs; this.resumes=resumes; this.mapper=mapper;
    }
    record Summary(long id,long resumeVersionId,long savedId,String jobTitle,String company,Instant createdAt) {}
    record Detail(long id,JobStore.Saved jobSnapshot,ResumeStore.Version resume,Instant createdAt) {}
    private record Snapshot(String json,long resume,Instant created) {}

    @Transactional
    public Detail create(long savedId,long versionId) {
        resumes.lock();
        var resume=resumes.get(versionId);
        var saved=jobs.savedOne(savedId);
        var job=saved.job().row();
        if ((!meaningful(job.responsibilities()) && !meaningful(saved.userResponsibilities())) ||
            (!meaningful(job.requirements()) && !meaningful(saved.userRequirements()))) {
            throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"岗位缺少有效职责或任职要求，请先补全 JD。");
        }
        long id=ResumeStore.insert(jdbc,"""
            insert into workbench(resume_version_id,saved_reference,job_title,company,job_snapshot) values(?,?,?,?,?)
            """,resume.id(),saved.id(),job.title(),job.company(),encode(mapper,saved));
        return get(id);
    }
    List<Summary> list() {
        return jdbc.query("select id,resume_version_id,saved_reference,job_title,company,created_at from workbench order by id desc",
            (r,i)->new Summary(r.getLong(1),r.getLong(2),r.getLong(3),r.getString(4),r.getString(5),r.getTimestamp(6).toInstant()));
    }
    @Transactional(readOnly=true)
    public Detail get(long id) {
        var row=jdbc.query("select job_snapshot,resume_version_id,created_at from workbench where id=?",
            (r,i)->new Snapshot(r.getString(1),r.getLong(2),r.getTimestamp(3).toInstant()),id)
            .stream().findFirst().orElseThrow(()->new NoSuchElementException("工作台不存在"));
        try { return new Detail(id,mapper.readValue(row.json(),JobStore.Saved.class),resumes.get(row.resume()),row.created()); }
        catch(JsonProcessingException e) { throw new IllegalStateException("岗位快照不可读"); }
    }
    @Transactional
    public void delete(long id) {
        jdbc.queryForList("select id from interview_session where workbench_id=? for update",Long.class,id);
        jdbc.update("""
            insert into interview_review_gc(review_id)
            select r.id from interview_review r join interview_session s on s.id=r.session_id where s.workbench_id=?
            """,id);
        jdbc.update("delete from workbench where id=?",id);
    }
    static boolean meaningful(String text) {
        var s=text.strip();
        return s.codePoints().filter(Character::isLetterOrDigit).limit(3).count()>=3 &&
            !s.matches("(?i)^(?:待补充?|待定|略|未知|无(?:要求)?|暂无.*|未提供|详情见.*|略见.*|仅(?:有)?摘要.*|摘要[:：]?|TBD|N/A)[\\s。.!！]*$");
    }
    static String encode(ObjectMapper mapper,Object value) {
        try{return mapper.writeValueAsString(value);}
        catch(JsonProcessingException e){throw new IllegalStateException("无法保存工作台数据");}
    }
}
