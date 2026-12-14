package career.jobs;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.sql.init.dependency.DependsOnDatabaseInitialization;
import org.springframework.context.annotation.Lazy;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@Lazy(false)
@DependsOnDatabaseInitialization
class LegacyDatabaseBoundary {
    LegacyDatabaseBoundary(JdbcTemplate db,TransactionTemplate tx,@Value("${career.account-mode:false}") String mode){
        if("true".equalsIgnoreCase(mode))return;
        if(!"false".equalsIgnoreCase(mode))throw new IllegalStateException("career.account-mode 必须为 true 或 false");
        tx.executeWithoutResult(status->{
            String realm=db.queryForObject("select realm from account_mail_realm where id=1 for update",String.class);
            if(realm==null){db.update("update account_mail_realm set realm='legacy' where id=1");}
            else if(!"legacy".equals(realm))throw new IllegalStateException("账号数据库不能由无登录工作台打开。请启用账号模式或使用独立单用户数据库。");
        });
    }
}
