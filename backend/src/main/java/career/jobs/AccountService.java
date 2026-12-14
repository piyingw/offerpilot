package career.jobs;

import java.time.Duration;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountService {
    static final Duration SESSION_LIFETIME=Duration.ofDays(7);
    record Profile(String email,String nickname,String targetRole,String targetCity,boolean profileCompleted) {}
    record Session(String token,Profile profile) {}
    private final AccountStore store;
    AccountService(AccountStore store){this.store=store;}
    String challenge(String email,String purpose){return store.challenge(email,purpose);}
    Session register(String challengeId,String code,String password){return store.register(challengeId,code,password);}
    Session login(String email,String password){return store.login(email,password);}
    void reset(String challengeId,String code,String password){store.reset(challengeId,code,password);}
    Profile me(String token){return store.profile(token);}
    Profile updateProfile(String token,String nickname,String targetRole,String targetCity){return store.updateProfile(token,nickname,targetRole,targetCity);}
    void logout(String token){store.logout(token);}
}
