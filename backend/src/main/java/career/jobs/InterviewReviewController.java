package career.jobs;

import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.NoSuchElementException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/workbenches/{wb}/interviews/{session}/review")
class InterviewReviewController {
    private final InterviewReviewService service;
    private final InterviewReviewStore store;
    InterviewReviewController(InterviewReviewService service,InterviewReviewStore store){this.service=service;this.store=store;}
    record Revision(Long expectedRevision) {}
    record Decision(Long expectedRevision,Map<String,String> selected) {}

    @GetMapping Object get(@PathVariable long wb,@PathVariable long session){
        var view=service.get(wb,session);
        return view==null?ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build():ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }
    @GetMapping("/disclosure") Object disclosure(@PathVariable long wb,@PathVariable long session,@RequestHeader("X-Career-Local") String local){
        JobController.requireLocal(local);
        // Preview stays local; final start separately validates the source permission flag.
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.snapshot(wb,session,"deepseek",true));
    }
    @PostMapping @ResponseStatus(ACCEPTED) Object start(@PathVariable long wb,@PathVariable long session,@RequestHeader("X-Career-Local") String local,@RequestBody InterviewReviewService.Start input){
        JobController.requireLocal(local);return service.start(wb,session,input);
    }
    @PostMapping("/retry") @ResponseStatus(ACCEPTED) Object retry(@PathVariable long wb,@PathVariable long session,@RequestHeader("X-Career-Local") String local,@RequestBody Revision input){
        JobController.requireLocal(local);return store.retry(wb,session,input.expectedRevision());
    }
    @PostMapping("/decision") @ResponseStatus(ACCEPTED) Object decide(@PathVariable long wb,@PathVariable long session,@RequestHeader("X-Career-Local") String local,@RequestBody Decision input){
        JobController.requireLocal(local);return store.decide(wb,session,input.expectedRevision(),input.selected());
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,String>> response(ResponseStatusException ex){return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error",ex.getReason()==null?"复盘操作未完成":ex.getReason()));}
    @ExceptionHandler(NoSuchElementException.class) @ResponseStatus(NOT_FOUND)
    Map<String,String> notFound(NoSuchElementException ex){return Map.of("error",ex.getMessage());}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(BAD_REQUEST)
    Map<String,String> invalid(IllegalArgumentException ex){return Map.of("error",ex.getMessage());}
}
