package career.jobs;

import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/account/workbenches")
@org.springframework.boot.autoconfigure.condition.ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountPreparationController {
    private final AccountInterviewContext ctx;
    private final WorkbenchStore workbenches;
    private final GapService gap;
    private final MaterialService materials;
    AccountPreparationController(AccountInterviewContext ctx,WorkbenchStore workbenches,GapService gap,MaterialService materials){this.ctx=ctx;this.workbenches=workbenches;this.gap=gap;this.materials=materials;}
    record OpenInput(long savedId,long resumeVersionId){}
    @GetMapping Object list(@CookieValue(name=AccountController.COOKIE,required=false) String session){return ctx.preparations(ctx.owner(session));}
    @PostMapping @ResponseStatus(CREATED) Object open(@CookieValue(name=AccountController.COOKIE,required=false) String session,@RequestBody OpenInput input){return ctx.prepare(ctx.owner(session),input.savedId(),input.resumeVersionId());}
    @GetMapping("/{id}") Object detail(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id){return workbenches.get(check(session,id));}
    @DeleteMapping("/{id}") @ResponseStatus(NO_CONTENT) void delete(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id){workbenches.delete(check(session,id));}
    private long check(String session,long id){return ctx.preparationId(ctx.owner(session),id);}
    record Consent(boolean allowProvider,boolean allowJobDisclosure) {}
    record PreviewInput(String kind,boolean allowProvider,boolean allowJobDisclosure) {}
    record ConfirmInput(String previewId,String text) {}
    record TextInput(String text) {}
    @GetMapping("/{id}/disclosure")
    Object disclosure(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id){
        check(session,id);return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).body(M2Inputs.from(workbenches.get(id)));
    }
    @GetMapping("/{id}/gap") Object gapHistory(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id){check(session,id);return gap.list(id);}
    @PostMapping("/{id}/gap") @ResponseStatus(CREATED)
    Object analyze(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id,@RequestBody Consent consent){
        check(session,id); return gap.run(id,consent.allowProvider(),consent.allowJobDisclosure());
    }
    @GetMapping("/{id}/materials") Object materials(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id){check(session,id);return materials.list(id);}
    @PostMapping("/{id}/materials/preview") @ResponseStatus(CREATED)
    Object preview(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id,@RequestBody PreviewInput body){
        check(session,id);return materials.preview(id,body.kind(),body.allowProvider(),body.allowJobDisclosure());
    }
    @DeleteMapping("/{id}/materials/preview/{token}") @ResponseStatus(NO_CONTENT)
    void discard(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id,@PathVariable String token){
        check(session,id);materials.discard(id,token);
    }
    @PostMapping("/{id}/materials")
    Object save(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id,@RequestBody ConfirmInput body){
        check(session,id);return materials.confirm(id,body.previewId(),body.text());
    }
    @PutMapping("/{id}/materials/{materialId}")
    Object edit(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id,@PathVariable long materialId,@RequestBody TextInput body){
        check(session,id);return materials.update(id,materialId,body.text());
    }
    @DeleteMapping("/{id}/materials/{materialId}") @ResponseStatus(NO_CONTENT)
    void remove(@CookieValue(name=AccountController.COOKIE,required=false) String session,@PathVariable long id,@PathVariable long materialId){
        check(session,id); materials.delete(id,materialId);
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String,String>> modelError(ResponseStatusException ex){return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error",ex.getReason()==null?"操作未完成":ex.getReason()));}
    @ExceptionHandler(NoSuchElementException.class) @ResponseStatus(NOT_FOUND)
    Map<String,String> notFound(NoSuchElementException ex){return Map.of("error",ex.getMessage());}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(BAD_REQUEST)
    Map<String,String> invalid(IllegalArgumentException ex){return Map.of("error",ex.getMessage());}
}
