package career.jobs;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.BeforeEach;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
    "spring.datasource.url=jdbc:h2:mem:career;MODE=MySQL;DB_CLOSE_DELAY=-1;DATABASE_TO_LOWER=TRUE",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver"
})
@AutoConfigureMockMvc
class JobFlowTest {
    @Autowired MockMvc mvc;
    static String header = "external_id,title,company,city,employment_type,hiring_track,source_url,responsibilities,requirements,expires_on\n";
    @Autowired JobStore store;
    @Autowired JobSearch search;
    @Autowired JdbcTemplate jdbc;
    @BeforeEach void reset() {
        for (String table : new String[] {"saved_job", "job_entry", "job_observation", "job_version", "import_batch"}) jdbc.update("delete from " + table);
    }
    JobImporter.Metadata meta(String kind, int day) {
        return new JobImporter.Metadata(kind, "school", LocalDate.of(2025, 1, day), "用于本地展示", true);
    }
    byte[] csv(String rows) { return ("\uFEFF" + header + rows).getBytes(StandardCharsets.UTF_8); }
    static String line(String id, String name, String company, String city, String type, String track, String req, String expires) {
        return String.join(",", id, name, company, city, type, track, "https://example.org/" + id, "开发模块", req, expires) + "\n";
    }
    @Test void importIsReplaySafeAndKindsAreIsolated() {
        var file = csv(line("a", "Java 后端实习", "甲", "杭州", "intern", "", "Java", ""));
        var first = store.importBatch(meta("simulated", 1), file);
        assertThat(first.created()).isEqualTo(1);
        assertThat(store.importBatch(meta("simulated", 1), file).batchId()).isEqualTo(first.batchId());
        assertThat(store.current("authorized")).isEmpty();
        assertThat(store.importBatch(meta("authorized", 1), file).created()).isEqualTo(1);
        assertThat(store.current("simulated")).hasSize(1);
    }
    @Test void invalidRowsAndConflictsNeverLeaveHalfABatch() {
        var a = line("a", "Java 后端岗", "甲", "杭州", "full_time", "campus", "Java", "");
        store.importBatch(meta("simulated", 2), csv(a));
        var b = line("b", "Java 后端岗", "乙", "杭州", "full_time", "campus", "Java", "");
        assertThatThrownBy(() -> store.importBatch(meta("simulated", 3), csv(b + "broken\n")))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("3");
        assertThatThrownBy(() -> store.importBatch(meta("simulated", 2), csv(b + a.replace("Java 后端岗", "更名"))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("冲突");
        assertThatThrownBy(() -> store.importBatch(meta("simulated", 1), csv(a)))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("旧");
        assertThat(jdbc.queryForObject("select count(*) from import_batch", Integer.class)).isEqualTo(1);
        assertThat(store.current("simulated")).hasSize(1);
    }
    @Test void urlAndAuthorizationAreValidated() {
        var file = csv(line("a", "Java 后端", "甲", "杭州", "", "", "", ""));
        assertThatThrownBy(() -> store.importBatch(new JobImporter.Metadata("authorized", "school", LocalDate.of(2025,1,1), "", false), file))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("授权");
        assertThatThrownBy(() -> JobImporter.read(csv(new String(file, StandardCharsets.UTF_8).split("\\n", 2)[1].replace("https://example.org/a", "javascript:foo"))))
            .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("链接");
    }
    @Test void strictFilteringUsesWorkCityAndHiringTrackRatherThanCompanyOrFullTime() {
        store.importBatch(meta("simulated", 1), csv(
            line("a", "Java 后端工程师", "甲", "杭州市", "full_time", "campus", "Java", "") +
            line("b", "Java 后端工程师", "杭州乙公司", "合肥", "full_time", "campus", "Java", "") +
            line("c", "Java 后端工程师", "丙", "杭州", "full_time", "", "Java", "") +
            line("d", "Java 后端工程师", "丁", "杭州", "full_time", "campus", "Java", "2025-01-01")));
        var results = search.query(new JobSearch.Query("simulated", "杭州", "campus", java.util.List.of("Java 后端"), false));
        assertThat(results.strict()).extracting(hit -> hit.job().row().externalId()).containsExactly("a");
        assertThat(results.pending()).extracting(hit -> hit.job().row().externalId()).containsExactly("c");
        assertThat(results.strict().getFirst().recruitmentState()).isEqualTo("unverified");
        assertThat(search.query(new JobSearch.Query("authorized", "杭州", "campus", java.util.List.of("Java 后端"), false)).available()).isFalse();
    }
    @Test void alternativeTermsStillRequireJavaBackendAndPreferencesOnlyRank() {
        store.importBatch(meta("simulated", 1), csv(
            line("a", "服务端开发实习生", "甲", "成都", "intern", "", "Java", "") +
            line("b", "服务端开发实习生", "乙", "深圳", "intern", "", "Java 和 Spring Boot", "") +
            line("c", "服务端开发实习生", "丙", "北京", "intern", "", "JavaScript", "")));
        var results = search.query(new JobSearch.Query("simulated", "", "intern", java.util.List.of("服务端开发"), true));
        assertThat(results.strict()).extracting(hit -> hit.job().row().externalId()).containsExactly("b", "a");
        assertThat(results.pending()).extracting(hit -> hit.job().row().externalId()).containsExactly("c");
    }
    @Test void savingKeepsOldVersionsAndSupplementDoesNotOverwriteSource() {
        String a = line("a", "Java 后端岗", "甲", "杭州", "full_time", "campus", "", "");
        store.importBatch(meta("simulated", 1), csv(a));
        var original = store.current("simulated").getFirst();
        long version = original.versionId();
        store.importBatch(meta("simulated", 2), csv(a));
        var latest = store.current("simulated").getFirst();
        assertThat(latest.versionId()).isEqualTo(version);
        var first = store.save(version, latest.batchId());
        assertThat(first.job().snapshotOn()).isEqualTo(latest.snapshotOn()).isNotEqualTo(original.snapshotOn());
        assertThat(first.hasAnalyzableJd()).isFalse();
        assertThat(store.save(version, latest.batchId()).id()).isEqualTo(first.id());
        store.importBatch(meta("simulated", 3), csv(a.replace("Java 后端岗", "Java 后端新岗")));
        var supplemented = store.updateJd(first.id(), "", "Java / MySQL");
        assertThat(supplemented.hasAnalyzableJd()).isTrue();
        assertThat(supplemented.job().row().title()).isEqualTo("Java 后端岗");
        assertThat(supplemented.job().row().requirements()).isEmpty();
        assertThat(supplemented.userRequirements()).isEqualTo("Java / MySQL");
        assertThat(store.saved()).hasSize(1);
    }
    @Test void preservesExternalIdCaseAcrossBatches() {
        store.importBatch(meta("simulated", 1), csv(line("RoleA", "Java 后端", "甲", "杭州", "intern", "", "Java", "") +
                line("rolea", "Java 后端", "乙", "杭州", "intern", "", "Java", "")));
        assertThat(store.current("simulated")).extracting(job -> job.row().externalId()).containsExactlyInAnyOrder("RoleA", "rolea");
    }
    @Test void negativeJavaEvidenceDoesNotMatchStrictly() {
        store.importBatch(meta("simulated", 1), csv(line("a", "非 Java 后端实习生", "甲", "杭州", "intern", "", "Python", "") +
                line("b", "服务端开发实习生", "乙", "杭州", "intern", "", "本岗位不使用 Java", "")));
        assertThat(search.query(new JobSearch.Query("simulated", "", "intern", java.util.List.of("Java 后端", "服务端开发"), false)).strict()).isEmpty();
    }
    @Test void malformedQuotesReportRecordLocation() {
        String rows = line("a", "Java 后端", "甲", "杭州", "intern", "", "Java", "") + "b,\"unfinished";
        assertThatThrownBy(() -> JobImporter.read(csv(rows))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("3");
    }
    @Test void deletingCollectionEntryIsIdempotentAndLeavesCatalogAndOtherSnapshotIntact() throws Exception {
        var file = csv(line("a", "Java 后端实习", "甲", "杭州", "intern", "", "", ""));
        store.importBatch(meta("simulated", 1), file);
        var first = store.current("simulated").getFirst();
        var keep = store.save(first.versionId(), first.batchId());
        store.importBatch(meta("simulated", 2), file);
        var second = store.current("simulated").getFirst();
        var remove = store.save(second.versionId(), second.batchId());
        store.updateJd(remove.id(), "", "补录 MySQL");

        mvc.perform(delete("/api/saved/{id}", remove.id())).andExpect(status().isBadRequest());
        assertThat(store.saved()).hasSize(2);
        mvc.perform(delete("/api/saved/{id}", remove.id()).header("X-Career-Local", "1")).andExpect(status().isNoContent());
        mvc.perform(delete("/api/saved/{id}", remove.id()).header("X-Career-Local", "1")).andExpect(status().isNoContent());
        mvc.perform(put("/api/saved/{id}/jd", remove.id()).header("X-Career-Local", "1")
            .contentType("application/json").content("{\"responsibilities\":\"重试\"}")).andExpect(status().isNotFound());
        assertThat(store.saved()).extracting(JobStore.Saved::id).containsExactly(keep.id());
        assertThat(store.current("simulated")).containsExactly(second);
        var recreated = store.save(second.versionId(), second.batchId());
        assertThat(recreated.id()).isNotEqualTo(remove.id());
        assertThat(recreated.userRequirements()).isEmpty();
    }

}
