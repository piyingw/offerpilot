package career.jobs;

import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/account/applications")
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class ApplicationTrackerController {
    private final AccountStore accounts; private final ApplicationLedger app;
    ApplicationTrackerController(AccountStore accounts,ApplicationLedger app){this.accounts=accounts;this.app=app;}
    @GetMapping Object list(@CookieValue(name=AccountController.COOKIE,required=false)String token){return app.list(accounts.owner(token));}
    @GetMapping("/material-options") Object options(@CookieValue(name=AccountController.COOKIE,required=false)String token){return app.options(accounts.owner(token));}
    @GetMapping("/{id}") Object get(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id){return app.detail(accounts.owner(token),id);}
    @PostMapping @ResponseStatus(HttpStatus.CREATED) Object add(@CookieValue(name=AccountController.COOKIE,required=false)String token,@RequestBody ApplicationLedger.Create input){return app.create(accounts.owner(token),input);}
    @PutMapping("/{id}") Object update(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id,@RequestBody ApplicationLedger.Edit input){return app.edit(accounts.owner(token),id,input);}
    @PostMapping("/{id}/stage") Object stage(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id,@RequestBody ApplicationLedger.Move input){return app.move(accounts.owner(token),id,input);}
    @DeleteMapping("/{id}") @ResponseStatus(HttpStatus.NO_CONTENT) void remove(@CookieValue(name=AccountController.COOKIE,required=false)String token,@PathVariable long id,@RequestParam long revision){app.remove(accounts.owner(token),id,revision);}
    @ExceptionHandler(ResponseStatusException.class) ResponseEntity<?> problem(ResponseStatusException e){return ResponseEntity.status(e.getStatusCode()).body(Map.of("error",e.getReason()==null?"请求未完成":e.getReason()));}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(HttpStatus.BAD_REQUEST) Object invalid(IllegalArgumentException e){return Map.of("error",e.getMessage());}
}
