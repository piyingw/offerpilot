package career.jobs;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/account")
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountInputsController {
    private final AccountInterviewContext ctx;
    AccountInputsController(AccountInterviewContext ctx){this.ctx=ctx;}
    record Save(long versionId,long batchId) {}
    record Supplement(String responsibilities,String requirements) {}
    record Resume(Long baseVersionId,String text) {}

    @GetMapping("/jobs") Object jobs(@CookieValue(name=AccountController.COOKIE,required=false)String token,@RequestParam(defaultValue="")String q){ctx.owner(token);return ctx.jobs(q);}
    @GetMapping("/saved") Object saved(@CookieValue(name=AccountController.COOKIE,required=false)String token){return ctx.saved(ctx.owner(token));}
    @PostMapping("/saved") Object save(@CookieValue(name=AccountController.COOKIE,required=false)String token,@RequestBody Save input){return ctx.save(ctx.owner(token),input.versionId(),input.batchId());}
    @PutMapping("/saved/{id}/jd") Object supplement(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id,@RequestBody Supplement input){return ctx.supplement(ctx.owner(token),id,input.responsibilities(),input.requirements());}
    @DeleteMapping("/saved/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void unsave(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id){ctx.unsave(ctx.owner(token),id);}
    @GetMapping("/resume") Object resumes(@CookieValue(name=AccountController.COOKIE,required=false)String token){return ctx.resumes(ctx.owner(token));}
    @GetMapping("/resume/versions/{id}") Object resume(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id){return ctx.resume(ctx.owner(token),id);}
    @PostMapping("/resume/versions") @ResponseStatus(HttpStatus.CREATED) Object append(@CookieValue(name=AccountController.COOKIE,required=false)String token,@RequestBody Resume input){return ctx.append(ctx.owner(token),input.baseVersionId(),input.text());}
    @DeleteMapping("/resume") @ResponseStatus(HttpStatus.NO_CONTENT) void clear(@CookieValue(name=AccountController.COOKIE,required=false)String token){ctx.clearResume(ctx.owner(token));}
    @ExceptionHandler(ResponseStatusException.class) ResponseEntity<?> problem(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("error",e.getReason()==null?"请求未完成":e.getReason()));}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST) Object invalid(IllegalArgumentException e){return Map.of("error",e.getMessage());}
}
