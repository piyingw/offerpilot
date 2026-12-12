package career.jobs;

import java.text.Normalizer;
import java.time.Clock;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class JobSearch {
    private static final Pattern JAVA = Pattern.compile("(?i)(?<![a-z0-9])java(?![a-z0-9])");
    private static final Pattern NEGATIVE_JAVA = Pattern.compile(
        "(?i)(?:非\\s*|non[-\\s]+|不(?:使用|需要|接受|招收|要求|做)\\s*|无需\\s*|不是\\s*|排除\\s*|no\\s+|not\\s+(?:using\\s+)?)java(?![a-z0-9])");
    private static final Pattern OTHER_STACK = Pattern.compile("(?i)(?<![a-z0-9])(?:python|golang|go|node\\.js|php|rust|c\\+\\+|c#|javascript|typescript)(?![a-z0-9])");
    private static final Set<String> TERMS = Set.of("java后端", "java开发", "服务端开发", "后端开发");
    private final JobStore store;
    private final Clock clock;

    JobSearch(JobStore store, Clock clock) { this.store = store; this.clock = clock; }
    record Query(String kind, String city, String nature, List<String> terms, boolean preferSpringBoot, List<Long> expectedBatchIds) {
        Query(String kind, String city, String nature, List<String> terms, boolean preferSpringBoot) {
            this(kind, city, nature, terms, preferSpringBoot, null);
        }
    }
    record Hit(JobStore.Job job, List<String> evidence, List<String> unresolved, boolean hasAnalyzableJd,
               String recruitmentState, boolean preferenceMatch) {}
    record Results(boolean available, List<Hit> strict, List<Hit> pending, List<JobStore.Batch> batches) {}

    @Transactional(readOnly = true)
    public Results query(Query request) {
        String kind = JobImporter.kind(request.kind());
        String city = city(JobImporter.value(request.city(), "工作城市", 80, false));
        if (request.nature() == null || !Set.of("intern", "campus").contains(request.nature())) throw new IllegalArgumentException("本期仅支持实习和校招");
        if (request.terms() == null || request.terms().isEmpty() || request.terms().size() > 3) throw new IllegalArgumentException("检索词数量无效");
        List<String> terms = request.terms().stream().map(JobSearch::normal).toList();
        if (!TERMS.containsAll(terms)) throw new IllegalArgumentException("检索词不在已验证的词库中");
        var all = store.current(kind);
        // Show only batches that contribute currently visible versions, not historical imports.
        var used = new HashSet<Long>();
        all.forEach(job -> used.add(job.batchId()));
        if (request.expectedBatchIds() != null && !used.equals(new HashSet<>(request.expectedBatchIds()))) {
            throw new IllegalArgumentException("岗位快照已变化，请重新发起完整搜索");
        }
        var batches = store.batches(kind).stream().filter(batch -> used.contains(batch.id())).toList();
        var strict = new ArrayList<Hit>();
        var pending = new ArrayList<Hit>();
        LocalDate today = LocalDate.now(clock);
        for (var job : all) {
            var row = job.row();
            if (row.expiresOn() != null && row.expiresOn().isBefore(today)) continue;
            String title = normal(row.title());
            if (terms.stream().noneMatch(title::contains)) continue;
            String workCity = city(row.city());
            if (!city.isEmpty() && !workCity.isEmpty() && !city.equals(workCity)) continue;
            boolean intern = request.nature().equals("intern");
            String natureField = intern ? row.employmentType() : row.hiringTrack();
            if (!natureField.equals("unknown") && !natureField.equals(request.nature())) continue;
            var evidence = new ArrayList<String>();
            var issues = new ArrayList<String>();
            if (!city.isEmpty()) {
                if (workCity.isEmpty()) issues.add("缺少工作城市");
                else evidence.add("工作城市：" + row.city());
            }
            if (natureField.equals("unknown")) issues.add(intern ? "未标明实习性质" : "未标明校招渠道");
            else evidence.add(intern ? "岗位性质：实习" : "招聘渠道：校招");
            String jd = row.responsibilities() + " " + row.requirements();
            boolean titleJava = JAVA.matcher(row.title()).find();
            boolean jdJava = JAVA.matcher(jd).find();
            boolean conflict = NEGATIVE_JAVA.matcher(row.title() + " " + jd).find() || (!titleJava && OTHER_STACK.matcher(row.title()).find());
            boolean backend = title.contains("后端") || title.contains("服务端") || title.contains("java开发");
            if (conflict) issues.add("标题或 JD 里有技术栈冲突，不能确认 Java 后端");
            else if (!backend || (!titleJava && !jdJava)) issues.add("标题或 JD 缺少 Java 后端证据");
            else evidence.add(titleJava ? "岗位标题含 Java 后端或 Java 开发" : "标题为服务端/后端，JD 含 Java");
            boolean boot = normal(row.title() + " " + row.responsibilities() + " " + row.requirements()).contains("springboot");
            if (boot && request.preferSpringBoot()) evidence.add("偏好：岗位内容提及 Spring Boot");
            var hit = new Hit(job, evidence, issues, !row.responsibilities().isBlank() && !row.requirements().isBlank(),
                row.expiresOn() == null ? "unverified" : "within_snapshot_expiry", boot && request.preferSpringBoot());
            (issues.isEmpty() ? strict : pending).add(hit);
        }
        Comparator<Hit> order = Comparator.comparing(Hit::preferenceMatch).reversed()
            .thenComparing(h -> h.job().snapshotOn(), Comparator.reverseOrder()).thenComparingLong(h -> h.job().versionId());
        strict.sort(order);
        pending.sort(order);
        return new Results(!all.isEmpty(), strict.stream().limit(50).toList(), pending.stream().limit(50).toList(), batches);
    }

    private static String city(String label) { return normal(label).replaceFirst("市$", ""); }
    private static String normal(String label) {
        return Normalizer.normalize(label == null ? "" : label, Normalizer.Form.NFKC).toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
    }
}
