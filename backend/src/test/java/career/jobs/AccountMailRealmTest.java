package career.jobs;

import java.util.UUID;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

class AccountMailRealmTest {
    final DriverManagerDataSource source=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
    final JdbcTemplate db=new JdbcTemplate(source);
    final TransactionTemplate tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    void migrate(String version){Flyway.configure().dataSource(source).target(version).load().migrate();}
    void start(String mode){new AccountMailRealm(db,tx,mode);}

    @Test void v8SyntheticUsersCannotBecomeVerifiedSmtpUsers(){
        migrate("8");db.update("insert into user_account(email,password_hash,created_at) values('demo@qq.com','demo',1)");migrate("9");
        assertThatThrownBy(()->start("smtp")).isInstanceOf(IllegalStateException.class);
        start("local"); assertThat(db.queryForObject("select count(*) from user_account",Integer.class)).isEqualTo(1);
    }
    @Test void v8PendingOrHistoricalChallengesAlsoKeepLocalBoundary(){
        migrate("8");db.update("insert into auth_challenge values(?,?,?,?,?,?,?,?)",UUID.randomUUID().toString(),"demo@qq.com","register","hash",0,true,0,1);migrate("9");
        assertThatThrownBy(()->start("smtp")).isInstanceOf(IllegalStateException.class);start("local");
    }
    @Test void sameRealmReopensButCannotDowngradeEvenWhenEmpty(){
        migrate("9");start("smtp");start("smtp");
        assertThatThrownBy(()->start("local")).isInstanceOf(IllegalStateException.class);
    }
    @Test void racingInstancesCannotBothClaimTheSameDatabase() throws Exception {
        migrate("9");var gate=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var local=pool.submit(()->claim("local",gate));var smtp=pool.submit(()->claim("smtp",gate));gate.countDown();
            assertThat(local.get(5,TimeUnit.SECONDS)).isNotEqualTo(smtp.get(5,TimeUnit.SECONDS));
        }
    }
    boolean claim(String mode,CountDownLatch gate) throws InterruptedException {
        gate.await();try{start(mode);return true;}catch(IllegalStateException otherRealm){return false;}
    }
}
