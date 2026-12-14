package career.jobs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Lazy(false)
@DependsOnDatabaseInitialization
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountMailRealm {
    AccountMailRealm(JdbcTemplate db,TransactionTemplate tx,@Value("${career.mail.mode:local}") String requested){
        if(!"local".equals(requested)&&!"smtp".equals(requested))throw new IllegalStateException("未知的邮箱验证模式");
        tx.executeWithoutResult(status->{
            String stored=db.queryForObject("select realm from account_mail_realm where id=1 for update",String.class);
            if(stored==null){
                db.update("update account_mail_realm set realm=? where id=1",requested);
            }else if(!requested.equals(stored)){
                throw new IllegalStateException("邮箱验证模式与账号数据库不匹配：本地测试和真实邮件必须使用独立的账号数据库");
            }
        });
    }
}
