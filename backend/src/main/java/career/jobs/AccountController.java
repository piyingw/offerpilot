package career.jobs;

import java.time.Duration;
import java.util.Map;
import java.util.Set;
import com.fasterxml.jackson.databind.node.ObjectNode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name="career.account-mode", havingValue="true")
class AccountController {
    static final String COOKIE="OP_SESSION";
    private final AccountService accounts;
    AccountController(AccountService accounts){this.accounts=accounts;}
    record ChallengeInput(String email,String purpose) {}
    record VerifyInput(String challengeId,String code,String password) {}
    record LoginInput(String email,String password) {}

    @PostMapping("/api/auth/challenges") @ResponseStatus(HttpStatus.ACCEPTED)
    Object challenge(@RequestBody ChallengeInput input){return Map.of("challengeId",accounts.challenge(input.email(),input.purpose()));}
    @PostMapping("/api/auth/register") @ResponseStatus(HttpStatus.CREATED)
    Object register(@RequestBody VerifyInput input,HttpServletRequest req,HttpServletResponse res){
        return establish(accounts.register(input.challengeId(),input.code(),input.password()),req,res);
    }
    @PostMapping("/api/auth/login")
    Object login(@RequestBody LoginInput input,HttpServletRequest req,HttpServletResponse res){
        return establish(accounts.login(input.email(),input.password()),req,res);
    }
    @PostMapping("/api/auth/reset-password") @ResponseStatus(HttpStatus.NO_CONTENT)
    void reset(@RequestBody VerifyInput input){accounts.reset(input.challengeId(),input.code(),input.password());}
    @PostMapping("/api/auth/logout") @ResponseStatus(HttpStatus.NO_CONTENT)
    void logout(@CookieValue(name=COOKIE,required=false) String token,HttpServletRequest req,HttpServletResponse res){
        accounts.logout(token);cookie(res,req,"",Duration.ZERO);
    }
    @GetMapping("/api/me") Object me(@CookieValue(name=COOKIE,required=false) String token){return accounts.me(token);}
    @PatchMapping("/api/me/profile") Object update(@CookieValue(name=COOKIE,required=false) String token,@RequestBody ObjectNode input){
        var allowed=Set.of("nickname","targetRole","targetCity");
        input.fields().forEachRemaining(field->{if(!allowed.contains(field.getKey())||!field.getValue().isTextual())
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"只能修改昵称、求职方向和意向城市");});
        return accounts.updateProfile(token,input.path("nickname").asText(null),input.path("targetRole").asText(null),input.path("targetCity").asText(null));
    }
    private static AccountService.Profile establish(AccountService.Session session,HttpServletRequest req,HttpServletResponse res){
        cookie(res,req,session.token(),AccountService.SESSION_LIFETIME);return session.profile();
    }
    private static void cookie(HttpServletResponse res,HttpServletRequest req,String value,Duration ttl){
        var cookie=ResponseCookie.from(COOKIE,value).path("/api").httpOnly(true).secure(req.isSecure()).sameSite("Strict").maxAge(ttl).build();
        res.addHeader(HttpHeaders.SET_COOKIE,cookie.toString());
    }
    @ExceptionHandler(ResponseStatusException.class) ResponseEntity<?> problem(ResponseStatusException e){
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("error",e.getReason()==null?"请求未完成":e.getReason()));
    }
    @ExceptionHandler(HttpMessageNotReadableException.class) @ResponseStatus(HttpStatus.BAD_REQUEST)
    Object invalid(){return Map.of("error","请输入有效的账号请求");}
}
