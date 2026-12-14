package career.jobs;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api/account/growth")
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class GrowthController {
    private final AccountStore accounts;
    private final GrowthPlans plans;
    GrowthController(AccountStore accounts,GrowthPlans plans){this.accounts=accounts;this.plans=plans;}
    @GetMapping("/plans") Object list(@CookieValue(name=AccountController.COOKIE,required=false)String token){return plans.list(accounts.owner(token));}
    @GetMapping("/sources") Object sources(@CookieValue(name=AccountController.COOKIE,required=false)String token){return plans.sources(accounts.owner(token));}
    @PostMapping("/plans") @ResponseStatus(CREATED) Object create(@CookieValue(name=AccountController.COOKIE,required=false)String token,@RequestBody GrowthPlans.Input body){return plans.save(accounts.owner(token),null,body);}
    @PutMapping("/plans/{id}") Object update(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id,@RequestBody GrowthPlans.Input body){return plans.save(accounts.owner(token),id,body);}
    @DeleteMapping("/plans/{id}") @ResponseStatus(NO_CONTENT) void delete(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id,@RequestParam long revision){plans.delete(accounts.owner(token),id,revision);}
    @ExceptionHandler(ResponseStatusException.class) ResponseEntity<?> problem(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("error",e.getReason()==null?"请求未完成":e.getReason()));}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(BAD_REQUEST) Object invalid(IllegalArgumentException e){return Map.of("error",e.getMessage());}
}
