package career.jobs;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class JobStore {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    JobStore(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    record Imported(long batchId, int rows, int created, int updated, int unchanged, boolean replay) {}
    record Batch(long id, String sourceKey, LocalDate snapshotOn, int rows) {}
    record Job(long versionId, long batchId, String kind, String sourceKey, LocalDate snapshotOn, JobImporter.Row row) {}
    record Saved(long id, Job job, String userResponsibilities, String userRequirements, boolean hasAnalyzableJd) {}
    private record Change(JobImporter.DataRow item, Job existing) {}

    @Transactional
    public Imported importBatch(JobImporter.Metadata input, byte[] bytes) {
        var meta = JobImporter.validate(input, LocalDate.now(clock));
        var rows = JobImporter.read(bytes);
        String hash = hash(bytes);
        // One short serialization point makes concurrent uploads deterministic without locking search reads.
        jdbc.queryForObject("select id from import_guard where id=1 for update", Integer.class);
        var duplicates = jdbc.query("select id from import_batch where data_kind=? and source_key=? and snapshot_on=? and digest=?",
            (rs, i) -> rs.getLong(1), meta.kind(), meta.sourceKey(), meta.snapshotOn(), hash);
        if (!duplicates.isEmpty()) return new Imported(duplicates.getFirst(), rows.size(), 0, 0, rows.size(), true);

        Map<String, Job> latest = new HashMap<>();
        jdbc.query(CURRENT + " where e.data_kind=? and e.source_key=?", (rs, i) -> job(rs), meta.kind(), meta.sourceKey())
            .forEach(j -> latest.put(j.row().externalId(), j));
        var changes = new ArrayList<Change>();
        for (var item : rows) {
            Job prior = latest.get(item.row().externalId());
            if (prior != null) {
                String prefix = "CSV 第 " + item.number() + " 条记录（含表头）：";
                if (meta.snapshotOn().isBefore(prior.snapshotOn())) throw new IllegalArgumentException(prefix + "快照早于已导入的记录，旧数据不能覆盖");
                if (meta.snapshotOn().equals(prior.snapshotOn()) && !item.row().equals(prior.row())) throw new IllegalArgumentException(prefix + "同日快照内容冲突");
            }
            changes.add(new Change(item, prior));
        }
        long batch = insert("insert into import_batch(data_kind,source_key,snapshot_on,rights_note,digest,row_count) values(?,?,?,?,?,?)",
                meta.kind(), meta.sourceKey(), meta.snapshotOn(), meta.rightsNote(), hash, rows.size());
        int created = 0, updated = 0, unchanged = 0;
        for (var change : changes) {
            var r = change.item().row();
            var old = change.existing();
            long version;
            if (old != null && r.equals(old.row())) { version = old.versionId(); unchanged++; }
            else {
                version = insert("""
                    insert into job_version(batch_id,external_id,title,company,city,employment_type,hiring_track,
                    source_url,responsibilities,requirements,expires_on) values(?,?,?,?,?,?,?,?,?,?,?)
                    """, batch, r.externalId(), r.title(), r.company(), r.city(), r.employmentType(), r.hiringTrack(),
                    r.sourceUrl(), r.responsibilities(), r.requirements(), r.expiresOn());
                if (old != null) updated++; else created++;
            }
            jdbc.update("insert into job_observation(version_id,batch_id) values(?,?)", version, batch);
            String externalKey = hash(r.externalId().getBytes(StandardCharsets.UTF_8));
            if (old == null) {
                jdbc.update("insert into job_entry(data_kind,source_key,external_key,version_id,last_batch_id) values(?,?,?,?,?)",
                    meta.kind(), meta.sourceKey(), externalKey, version, batch);
            } else {
                jdbc.update("update job_entry set version_id=?,last_batch_id=? where data_kind=? and source_key=? and external_key=?",
                    version, batch, meta.kind(), meta.sourceKey(), externalKey);
            }
        }
        return new Imported(batch, rows.size(), created, updated, unchanged, false);
    }

    private static final String CURRENT = """
        select v.*,b.id as visible_batch_id,b.data_kind,b.source_key,b.snapshot_on from job_entry e
        join job_version v on e.version_id=v.id join import_batch b on e.last_batch_id=b.id
        """;

    List<Job> current(String kind) {
        return jdbc.query(CURRENT + " where e.data_kind=? order by v.id", (rs, i) -> job(rs), JobImporter.kind(kind));
    }

    List<Batch> batches(String kind) {
        return jdbc.query("select id,source_key,snapshot_on,row_count from import_batch where data_kind=? order by snapshot_on desc,id desc",
            (rs, i) -> new Batch(rs.getLong(1), rs.getString(2), rs.getObject(3, LocalDate.class), rs.getInt(4)), JobImporter.kind(kind));
    }

    private static Job job(ResultSet rs) throws SQLException {
        return new Job(rs.getLong("id"), rs.getLong("visible_batch_id"), rs.getString("data_kind"), rs.getString("source_key"),
            rs.getObject("snapshot_on", LocalDate.class), new JobImporter.Row(rs.getString("external_id"), rs.getString("title"),
            rs.getString("company"), rs.getString("city"), rs.getString("employment_type"), rs.getString("hiring_track"),
            rs.getString("source_url"), rs.getString("responsibilities"), rs.getString("requirements"), rs.getObject("expires_on", LocalDate.class)));
    }

    private static final String SAVED = """
        select v.*,b.id as visible_batch_id,b.data_kind,b.source_key,b.snapshot_on,
        s.id as saved_id,s.user_responsibilities,s.user_requirements from saved_job s
        join job_version v on s.version_id=v.id join import_batch b on s.observed_batch_id=b.id
        """;

    @Transactional
    public Saved save(long versionId, long batchId) {
        var observed = jdbc.query("select version_id from job_observation where version_id=? and batch_id=? for update",
            (r, i) -> r.getLong(1), versionId, batchId);
        if (observed.isEmpty()) throw new NoSuchElementException("此批次没有对应岗位版本");
        var existing = jdbc.query(SAVED + " where s.version_id=? and s.observed_batch_id=?", (rs, i) -> saved(rs), versionId, batchId);
        if (!existing.isEmpty()) return existing.getFirst();
        long id = insert("insert into saved_job(version_id,observed_batch_id,user_responsibilities,user_requirements) values(?,?,?,?)",
            versionId, batchId, "", "");
        return savedOne(id);
    }

    List<Saved> saved() { return jdbc.query(SAVED + " order by s.id desc", (rs, i) -> saved(rs)); }

    @Transactional
    public Saved updateJd(long id, String responsibilities, String requirements) {
        String r = JobImporter.value(responsibilities, "补充职责", JobImporter.JD_MAX, false);
        String q = JobImporter.value(requirements, "补充任职要求", JobImporter.JD_MAX, false);
        if (jdbc.update("update saved_job set user_responsibilities=?,user_requirements=? where id=?", r, q, id) == 0) {
            throw new NoSuchElementException("收藏不存在");
        }
        return savedOne(id);
    }

    void unsave(long id) {
        jdbc.update("delete from saved_job where id=?", id);
    }

    Saved savedOne(long id) {
        return jdbc.query(SAVED + " where s.id=?", (rs, i) -> saved(rs), id).stream().findFirst()
            .orElseThrow(() -> new NoSuchElementException("收藏不存在"));
    }

    private static Saved saved(ResultSet rs) throws SQLException {
        Job job = job(rs);
        String duties = rs.getString("user_responsibilities"), requirements = rs.getString("user_requirements");
        return new Saved(rs.getLong("saved_id"), job, duties, requirements,
            (!job.row().responsibilities().isBlank() || !duties.isBlank()) && (!job.row().requirements().isBlank() || !requirements.isBlank()));
    }

    private long insert(String sql, Object... args) {
        var keys = new GeneratedKeyHolder();
        jdbc.update(conn -> {
            var ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    private static String hash(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (NoSuchAlgorithmException ex) { throw new IllegalStateException(ex); }
    }
}
