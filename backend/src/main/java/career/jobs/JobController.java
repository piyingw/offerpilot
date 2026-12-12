package career.jobs;

import java.io.IOException;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartFile;

@RestController
class JobController {
    private final JobStore store;
    private final JobSearch search;
    private final RestClient agent;

    JobController(JobStore store, JobSearch search, @Value("${career.agent-url}") String agentUrl) {
        this.store = store;
        this.search = search;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build());
        factory.setReadTimeout(Duration.ofSeconds(15));
        this.agent = RestClient.builder().baseUrl(agentUrl).requestFactory(factory).build();
    }

    record SearchInput(String query, String kind) {}
    record SaveInput(long versionId, long batchId) {}
    record JdInput(String responsibilities, String requirements) {}

    @GetMapping("/api/batches")
    Object batches(@RequestParam String kind) { return store.batches(kind); }

    @PostMapping(value="/api/imports", consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
    JobStore.Imported imports(@RequestHeader("X-Career-Local") String local, @RequestParam MultipartFile file,
            @RequestParam String kind, @RequestParam String sourceKey, @RequestParam LocalDate snapshotOn,
            @RequestParam(defaultValue="") String rightsNote, @RequestParam(defaultValue="false") boolean rightsAccepted) {
        requireLocal(local);
        try {
            return store.importBatch(new JobImporter.Metadata(kind, sourceKey, snapshotOn, rightsNote, rightsAccepted), file.getBytes());
        } catch (IOException e) { throw new IllegalArgumentException("无法读取上传的 CSV"); }
    }

    @PostMapping(value="/api/search", consumes=MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<String> search(@RequestHeader("X-Career-Local") String local, @RequestBody SearchInput input) {
        requireLocal(local);
        String kind = JobImporter.kind(input.kind());
        String text = JobImporter.value(input.query(), "求职目标", 200, true);
        try {
            String response = agent.post().uri("/search").contentType(MediaType.APPLICATION_JSON)
                .body(new SearchInput(text, kind)).retrieve().body(String.class);
            if (response == null) throw new RestClientException("empty agent response");
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(response);
        } catch (RestClientException ex) { throw new SearchUnavailable(); }
    }

    @PostMapping(value="/internal/jobs/query", consumes=MediaType.APPLICATION_JSON_VALUE)
    JobSearch.Results query(@RequestBody JobSearch.Query query) { return search.query(query); }

    @PostMapping(value="/api/saved", consumes=MediaType.APPLICATION_JSON_VALUE)
    JobStore.Saved save(@RequestHeader("X-Career-Local") String local, @RequestBody SaveInput input) {
        requireLocal(local);
        return store.save(input.versionId(), input.batchId());
    }

    @GetMapping("/api/saved")
    Object saved() { return store.saved(); }

    @PutMapping(value="/api/saved/{id}/jd", consumes=MediaType.APPLICATION_JSON_VALUE)
    JobStore.Saved supplement(@RequestHeader("X-Career-Local") String local, @PathVariable long id, @RequestBody JdInput input) {
        requireLocal(local);
        return store.updateJd(id, input.responsibilities(), input.requirements());
    }

    @DeleteMapping("/api/saved/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void unsave(@RequestHeader("X-Career-Local") String local, @PathVariable long id) {
        requireLocal(local);
        store.unsave(id);
    }

    static void requireLocal(String marker) {
        // Cross-origin pages cannot attach this non-simple header without a CORS preflight. No CORS is enabled.
        // This is not user authentication: keep the M1 app on loopback only.
        if (!"1".equals(marker)) throw new IllegalArgumentException("此操作需从本地工作台发起");
    }

    private static class SearchUnavailable extends RuntimeException {}

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid(IllegalArgumentException ex) { return problem(HttpStatus.BAD_REQUEST,ex.getMessage()); }
    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Map<String, String>> missing(NoSuchElementException ex) { return problem(HttpStatus.NOT_FOUND,ex.getMessage()); }
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, String>> sizeLimit() { return problem(HttpStatus.PAYLOAD_TOO_LARGE,"CSV 超过 2 MiB"); }
    @ExceptionHandler(SearchUnavailable.class)
    ResponseEntity<Map<String, String>> unavailable() { return problem(HttpStatus.BAD_GATEWAY,"Agent 服务暂时不可用，未执行搜索"); }
    private ResponseEntity<Map<String, String>> problem(HttpStatus code, String error) { return ResponseEntity.status(code).body(Map.of("error",error)); }
}
