package career.jobs;

import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/workbenches/{workbench}/interviews")
class InterviewController {
    private final InterviewService service;
    private final InterviewStore store;
    InterviewController(InterviewService service,InterviewStore store){this.service=service;this.store=store;}
    record Progress(Long expectedRevision) {}
    record AnswerPreview(Long expectedRevision,int number,String answer) {}
    @GetMapping Object list(@PathVariable long workbench){return service.list(workbench);}
    @GetMapping("/focus") Object focuses(@PathVariable long workbench) {
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(service.focuses(workbench));
    }
    @GetMapping("/{id}") Object get(@PathVariable long workbench,@PathVariable long id){return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(store.get(workbench,id));}
    @PostMapping @ResponseStatus(CREATED)
    Object create(@PathVariable long workbench,@RequestHeader("X-Career-Local") String local,@RequestBody InterviewService.Create input){
        JobController.requireLocal(local);return service.create(workbench,input);
    }
    @PostMapping("/{id}/next")
    Object next(@PathVariable long workbench,@PathVariable long id,@RequestHeader("X-Career-Local") String local,@RequestBody Progress input){
        JobController.requireLocal(local);return service.next(workbench,id,input.expectedRevision());
    }
    @PostMapping("/{id}/answers")
    Object answer(@PathVariable long workbench,@PathVariable long id,@RequestHeader("X-Career-Local") String local,@RequestBody InterviewStore.Answer input){
        JobController.requireLocal(local);return store.answer(workbench,id,input);
    }
    @PostMapping("/{id}/answer-disclosure")
    Object answerDisclosure(@PathVariable long workbench,@PathVariable long id,@RequestHeader("X-Career-Local") String local,@RequestBody AnswerPreview input){
        JobController.requireLocal(local);
        var session=store.get(workbench,id);
        InterviewStore.current(session,input.expectedRevision(),InterviewStore.AWAITING);
        if(!"deepseek".equals(session.mode()) || session.turns().isEmpty() || session.turns().getLast().number()!=input.number())
            throw InterviewStore.conflict();
        var answer=InterviewStore.validAnswer(input.answer(),false);
        return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(Map.of("text",M2Inputs.mask(answer)));
    }
    @PostMapping("/{id}/finish")
    Object finish(@PathVariable long workbench,@PathVariable long id,@RequestHeader("X-Career-Local") String local,@RequestBody Progress input){
        JobController.requireLocal(local);return store.finish(workbench,id,input.expectedRevision());
    }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,String>> failure(ResponseStatusException ex){return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error",ex.getReason()==null?"面试操作未完成":ex.getReason()));}
    @ExceptionHandler(NoSuchElementException.class) @ResponseStatus(NOT_FOUND)
    Map<String,String> notFound(NoSuchElementException ex){return Map.of("error",ex.getMessage());}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(BAD_REQUEST)
    Map<String,String> invalid(IllegalArgumentException ex){return Map.of("error",ex.getMessage());}
}
