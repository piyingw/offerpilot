package career.jobs;

import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
class WorkbenchController {
    private final ResumeStore resumes;
    private final WorkbenchStore workbenches;
    private final GapService gap;
    private final MaterialService materials;
    WorkbenchController(ResumeStore resumes,WorkbenchStore workbenches,GapService gap,MaterialService materials){
        this.resumes=resumes;this.workbenches=workbenches;this.gap=gap;this.materials=materials;
    }
    record ResumeInput(Long baseVersionId,String text) {}
    record OpenInput(long savedId,long resumeVersionId) {}
    @GetMapping("/api/resume") Object resume(){return resumes.history();}
    @GetMapping("/api/resume/versions/{id}") Object resumeVersion(@PathVariable long id){return resumes.get(id);}
    @PostMapping("/api/resume/versions") @ResponseStatus(CREATED)
    Object writeResume(@RequestHeader("X-Career-Local") String local,@RequestBody ResumeInput input){
        JobController.requireLocal(local); return resumes.append(input.baseVersionId(),input.text());
    }
    @DeleteMapping("/api/resume") @ResponseStatus(NO_CONTENT)
    void deleteResume(@RequestHeader("X-Career-Local") String local){JobController.requireLocal(local);resumes.deleteAll();}
    @GetMapping("/api/workbenches") Object list(){return workbenches.list();}
    @GetMapping("/api/workbenches/{id}") Object detail(@PathVariable long id){return workbenches.get(id);}
    @PostMapping("/api/workbenches") @ResponseStatus(CREATED)
    Object open(@RequestHeader("X-Career-Local") String local,@RequestBody OpenInput input){
        JobController.requireLocal(local);return workbenches.create(input.savedId(),input.resumeVersionId());
    }
    @DeleteMapping("/api/workbenches/{id}") @ResponseStatus(NO_CONTENT)
    void delete(@RequestHeader("X-Career-Local") String local,@PathVariable long id){JobController.requireLocal(local);workbenches.delete(id);}
    record Consent(boolean allowProvider,boolean allowJobDisclosure) {}
    record PreviewInput(String kind,boolean allowProvider,boolean allowJobDisclosure) {}
    record ConfirmInput(String previewId,String text) {}
    record TextInput(String text) {}
    @GetMapping("/api/workbenches/{id}/disclosure")
    Object disclosure(@RequestHeader("X-Career-Local") String local,@PathVariable long id){
        JobController.requireLocal(local);return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(M2Inputs.from(workbenches.get(id)));
    }
    @GetMapping("/api/workbenches/{id}/gap") Object gapHistory(@PathVariable long id){return gap.list(id);}
    @PostMapping("/api/workbenches/{id}/gap") @ResponseStatus(CREATED)
    Object analyze(@RequestHeader("X-Career-Local") String local,@PathVariable long id,@RequestBody Consent consent){
        JobController.requireLocal(local); return gap.run(id,consent.allowProvider(),consent.allowJobDisclosure());
    }
    @GetMapping("/api/workbenches/{id}/materials") Object materials(@PathVariable long id){return materials.list(id);}
    @PostMapping("/api/workbenches/{id}/materials/preview") @ResponseStatus(CREATED)
    Object preview(@RequestHeader("X-Career-Local") String local,@PathVariable long id,@RequestBody PreviewInput body){
        JobController.requireLocal(local);return materials.preview(id,body.kind(),body.allowProvider(),body.allowJobDisclosure());
    }
    @DeleteMapping("/api/workbenches/{id}/materials/preview/{token}") @ResponseStatus(NO_CONTENT)
    void discard(@RequestHeader("X-Career-Local") String local,@PathVariable long id,@PathVariable String token){
        JobController.requireLocal(local);materials.discard(id,token);
    }
    @PostMapping("/api/workbenches/{id}/materials")
    Object save(@RequestHeader("X-Career-Local") String local,@PathVariable long id,@RequestBody ConfirmInput body){
        JobController.requireLocal(local);return materials.confirm(id,body.previewId(),body.text());
    }
    @PutMapping("/api/workbenches/{id}/materials/{materialId}")
    Object edit(@RequestHeader("X-Career-Local") String local,@PathVariable long id,@PathVariable long materialId,@RequestBody TextInput body){
        JobController.requireLocal(local);return materials.update(id,materialId,body.text());
    }
    @DeleteMapping("/api/workbenches/{id}/materials/{materialId}") @ResponseStatus(NO_CONTENT)
    void remove(@RequestHeader("X-Career-Local") String local,@PathVariable long id,@PathVariable long materialId){
        JobController.requireLocal(local); materials.delete(id,materialId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,String>> modelError(ResponseStatusException ex){return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error",ex.getReason()==null?"操作未完成":ex.getReason()));}
    @ExceptionHandler(NoSuchElementException.class) @ResponseStatus(NOT_FOUND)
    Map<String,String> notFound(NoSuchElementException ex){return Map.of("error",ex.getMessage());}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(BAD_REQUEST)
    Map<String,String> invalid(IllegalArgumentException ex){return Map.of("error",ex.getMessage());}
}
