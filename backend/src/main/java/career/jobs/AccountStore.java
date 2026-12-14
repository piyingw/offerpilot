package career.jobs;

import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Component
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountStore {
    private static final Pattern EMAIL=Pattern.compile("[a-z0-9](?:[a-z0-9._+-]{0,62}[a-z0-9])?@qq\\.com");
    private static final Pattern TOKEN=Pattern.compile("[A-Za-z0-9_-]{43}");
    private static final long MINUTE=60_000L;
    private final JdbcTemplate db;
    private final TransactionTemplate tx;
    private final Clock clock;
    private final AccountMailDelivery delivery;
    private final SecureRandom random=new SecureRandom();
    private final BCryptPasswordEncoder passwords=new BCryptPasswordEncoder(11);
    private final String dummyHash=passwords.encode(UUID.randomUUID().toString());
    private final byte[] challengeKey=new byte[32];

    AccountStore(JdbcTemplate db,TransactionTemplate tx,Clock clock,AccountMailDelivery delivery) {
        this.db=db;this.tx=tx;this.clock=clock;this.delivery=delivery;
        random.nextBytes(challengeKey);
    }

    private record Challenge(String email,String purpose,String hash,int attempts,boolean consumed,long expiresAt) {}
    private record Account(long id,String hash) {}
    private record Issued(String id,AccountMailDelivery.Notice notice) {}
    private record LoginResult(AccountService.Session session,boolean limited) {}

    String challenge(String rawEmail,String purpose){
        String email=email(rawEmail);
        if(!"register".equals(purpose)&&!"reset".equals(purpose))throw bad("验证码用途无效");
        Issued issued=tx.execute(status->{
            lockIssueGuard();
            long now=clock.millis();
            if(count("select count(*) from auth_challenge where email=? and purpose=? and created_at>?",email,purpose,now-MINUTE)>0 ||
               count("select count(*) from auth_challenge where email=? and created_at>?",email,now-60*MINUTE)>=8 ||
               count("select count(*) from auth_challenge where created_at>?",now-MINUTE)>=80)
                throw new ResponseStatusException(TOO_MANY_REQUESTS,"请求过于频繁，请稍后再试");
            boolean exists=count("select count(*) from user_account where email=?",email)>0;
            String id=UUID.randomUUID().toString(),code=String.format(Locale.ROOT,"%06d",random.nextInt(1_000_000));
            long expires=now+10*MINUTE;
            db.update("delete from auth_challenge where created_at<?",now-24*60*MINUTE);
            db.update("update auth_challenge set consumed=true where email=? and purpose=? and consumed=false",email,purpose);
            boolean deliver="register".equals(purpose)?!exists:exists;
            db.update("insert into auth_challenge(id,email,purpose,code_hash,attempts,consumed,created_at,expires_at) values(?,?,?,?,0,?,?,?)",
                id,email,purpose,proof(id,code),!deliver,now,expires);
            return new Issued(id,deliver?new AccountMailDelivery.Notice(id,email,purpose,code,Instant.ofEpochMilli(expires).toString()):null);
        });
        if(issued.notice()!=null){
            try {delivery.send(issued.notice());}
            catch(RuntimeException ex){db.update("update auth_challenge set consumed=true where id=?",issued.id());throw ex;}
        }
        return issued.id();
    }

    AccountService.Session register(String id,String code,String password){
        validatePassword(password);
        AccountService.Session session=tx.execute(status->{
            String email=consume(id,code,"register");
            if(email==null||count("select count(*) from user_account where email=?",email)>0)return null;
            db.update("insert into user_account(email,password_hash,created_at) values(?,?,?)",email,passwords.encode(password),clock.millis());
            long owner=db.queryForObject("select id from user_account where email=?",Long.class,email);
            db.update("insert into user_profile(user_id,nickname,target_role,target_city) values(?,'','','')",owner);
            return newSession(owner);
        });
        if(session==null)throw invalidChallenge();
        return session;
    }

    void reset(String id,String code,String password){
        validatePassword(password);
        boolean changed=Boolean.TRUE.equals(tx.execute(status->{
            String email=consume(id,code,"reset");
            if(email==null)return false;
            Account account=account(email);
            if(account==null)return false;
            db.update("update user_account set password_hash=? where id=?",passwords.encode(password),account.id());
            db.update("delete from auth_session where user_id=?",account.id());
            db.update("delete from auth_login_limit where bucket=?",sha(email));
            return true;
        }));
        if(!changed)throw invalidChallenge();
    }

    AccountService.Session login(String rawEmail,String password){
        String email=email(rawEmail);
        if(password==null || password.isEmpty() || password.getBytes(StandardCharsets.UTF_8).length>72)throw unauthorizedLogin();
        LoginResult result=tx.execute(status->{
            lockIssueGuard();
            long now=clock.millis(); String bucket=sha(email);
            db.update("delete from auth_login_limit where started_at<=?",now-15*MINUTE);
            if(count("select count(*) from auth_login_limit where bucket=? and failures>=8",bucket)>0)
                return new LoginResult(null,true);
            Account account=account(email);
            if(!passwords.matches(password,account==null?dummyHash:account.hash())||account==null){
                if(db.update("update auth_login_limit set failures=failures+1 where bucket=?",bucket)==0)
                    db.update("insert into auth_login_limit(bucket,failures,started_at) values(?,1,?)",bucket,now);
                return new LoginResult(null,false);
            }
            db.update("delete from auth_login_limit where bucket=?",bucket);
            return new LoginResult(newSession(account.id()),false);
        });
        if(result.limited())throw new ResponseStatusException(TOO_MANY_REQUESTS,"尝试次数过多，请稍后再试");
        if(result.session()==null)throw unauthorizedLogin();
        return result.session();
    }

    AccountService.Profile profile(String token){return readProfile(owner(token));}
    AccountService.Profile updateProfile(String token,String nickname,String targetRole,String targetCity){
        return tx.execute(status->{
            long owner=owner(token);
            AccountService.Profile current=readProfile(owner);
            db.update("update user_profile set nickname=?,target_role=?,target_city=?,profile_completed=true where user_id=?",
                field(nickname,current.nickname(),40),field(targetRole,current.targetRole(),100),field(targetCity,current.targetCity(),80),owner);
            return readProfile(owner);
        });
    }
    void logout(String token){ if(token!=null&&TOKEN.matcher(token).matches())db.update("delete from auth_session where token_hash=?",sha(token)); }

    private String consume(String id,String code,String purpose){
        if(id==null||id.length()!=36||code==null||!code.matches("[0-9]{6}"))return null;
        List<Challenge> rows=db.query("select email,purpose,code_hash,attempts,consumed,expires_at from auth_challenge where id=? for update",
            (r,n)->new Challenge(r.getString(1),r.getString(2),r.getString(3),r.getInt(4),r.getBoolean(5),r.getLong(6)),id);
        if(rows.isEmpty())return null;
        Challenge ch=rows.getFirst();
        if(ch.consumed()||ch.attempts()>=5||ch.expiresAt()<=clock.millis()||!purpose.equals(ch.purpose()))return null;
        if(!MessageDigest.isEqual(proof(id,code).getBytes(StandardCharsets.US_ASCII),ch.hash().getBytes(StandardCharsets.US_ASCII))){
            db.update("update auth_challenge set attempts=attempts+1 where id=?",id);
            return null;
        }
        db.update("update auth_challenge set consumed=true where id=?",id);
        return ch.email();
    }
    private Account account(String email){return db.query("select id,password_hash from user_account where email=? for update",
        (r,n)->new Account(r.getLong(1),r.getString(2)),email).stream().findFirst().orElse(null);}
    long owner(String token){
        if(token!=null&&TOKEN.matcher(token).matches()){
            var ids=db.queryForList("select user_id from auth_session where token_hash=? and expires_at>?",Long.class,sha(token),clock.millis());
            if(!ids.isEmpty())return ids.getFirst();
        }
        throw new ResponseStatusException(UNAUTHORIZED,"请先登录");
    }
    private AccountService.Session newSession(long owner){
        byte[] bytes=new byte[32];random.nextBytes(bytes);
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        db.update("delete from auth_session where expires_at<=?",clock.millis());
        db.update("insert into auth_session(token_hash,user_id,expires_at) values(?,?,?)",sha(token),owner,clock.millis()+AccountService.SESSION_LIFETIME.toMillis());
        return new AccountService.Session(token,readProfile(owner));
    }
    private AccountService.Profile readProfile(long owner){return db.queryForObject("select a.email,p.nickname,p.target_role,p.target_city,p.profile_completed from user_profile p join user_account a on p.user_id=a.id where a.id=?",
        (r,n)->new AccountService.Profile(r.getString(1),r.getString(2),r.getString(3),r.getString(4),r.getBoolean(5)),owner);}
    private long count(String sql,Object... args){return db.queryForObject(sql,Long.class,args);}
    private void lockIssueGuard(){db.queryForObject("select id from auth_issue_guard where id=1 for update",Integer.class);}
    private String proof(String id,String code){
        try {Mac h=Mac.getInstance("HmacSHA256");h.init(new SecretKeySpec(challengeKey,"HmacSHA256"));return HexFormat.of().formatHex(h.doFinal((id+":"+code).getBytes(StandardCharsets.UTF_8)));}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    private static String sha(String value){
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static String email(String value){
        String normalized=value==null?"":value.trim().toLowerCase(Locale.ROOT);
        if(normalized.length()>120||!EMAIL.matcher(normalized).matches()||normalized.contains(".."))throw bad("请输入有效的 QQ 邮箱");
        return normalized;
    }
    private static String field(String input,String previous,int max){
        if(input==null)return previous;
        String value=input.strip();
        if(value.length()>max||value.chars().anyMatch(Character::isISOControl))throw bad("资料字段过长或包含控制字符");
        return value;
    }
    private static void validatePassword(String password){
        if(password==null||password.length()<8||password.length()>64||password.isBlank()||password.getBytes(StandardCharsets.UTF_8).length>72)
            throw bad("密码须为 8–64 个字符，且不超过 72 个 UTF-8 字节");
    }
    private static ResponseStatusException bad(String message){return new ResponseStatusException(BAD_REQUEST,message);}
    private static ResponseStatusException unauthorizedLogin(){return new ResponseStatusException(UNAUTHORIZED,"邮箱或密码不正确");}
    private static ResponseStatusException invalidChallenge(){return bad("验证码无效、已过期或已使用，请重新获取");}
}
