package career.jobs;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
class ResumeStore {
    private final JdbcTemplate jdbc;
    ResumeStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }
    record Version(long id,String text,Instant createdAt) {}
    record Summary(long id,Instant createdAt) {}
    record History(Long latestId,List<Summary> versions) {}

    History history() {
        var list=jdbc.query("select id,created_at from resume_version order by id desc",(r,i)->new Summary(r.getLong(1),r.getTimestamp(2).toInstant()));
        return new History(list.isEmpty()?null:list.getFirst().id(),list);
    }
    Version get(long id) {
        return jdbc.query("select id,body,created_at from resume_version where id=?",
            (r,i)->new Version(r.getLong(1),r.getString(2),r.getTimestamp(3).toInstant()),id)
            .stream().findFirst().orElseThrow(()->new NoSuchElementException("简历版本不存在"));
    }
    void lock() { jdbc.queryForObject("select id from resume_guard where id=1 for update",Integer.class); }

    @Transactional
    public Version append(Long base,String text) {
        if(text==null||text.isBlank())throw new IllegalArgumentException("简历正文不能为空");
        if(text.codePointCount(0,text.length())>16000||text.indexOf(0)>=0)
            throw new IllegalArgumentException("简历正文超过 16,000 字符或含无效内容");
        lock();
        Long current=jdbc.queryForObject("select max(id) from resume_version",Long.class);
        if (!Objects.equals(base,current)) throw new ResponseStatusException(CONFLICT,"简历已变化，请重新加载最新版本。旧版本不会被覆盖。");
        return get(insert(jdbc,"insert into resume_version(body) values(?)",text));
    }

    @Transactional
    public void deleteAll() {
        lock();
        var refs=jdbc.queryForList("select id from workbench order by id",Long.class);
        if (!refs.isEmpty()) throw new ResponseStatusException(CONFLICT,"仍有工作台引用简历版本，请先删除工作台 " + refs);
        jdbc.update("delete from resume_version");
    }

    static long insert(JdbcTemplate jdbc,String sql,Object... args) {
        var keys=new GeneratedKeyHolder();
        jdbc.update(conn->{
            var ps=conn.prepareStatement(sql,new String[]{"id"});
            for(int i=0;i<args.length;i++) ps.setObject(i+1,args[i]);
            return ps;
        },keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }
}
