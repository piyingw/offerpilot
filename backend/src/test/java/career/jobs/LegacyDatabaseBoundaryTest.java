package career.jobs;

import java.util.UUID;
import java.util.concurrent.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

class LegacyDatabaseBoundaryTest {
    final DriverManagerDataSource source=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
    final JdbcTemplate db=new JdbcTemplate(source);
    final TransactionTemplate tx=new TransactionTemplate(new DataSourceTransactionManager(source));
    @BeforeEach void migrate(){Flyway.configure().dataSource(source).target("9").load().migrate();}
    @Test void legacyNeverServesAnAccountDatabase(){
        for(String realm:new String[]{"local","smtp"}){
            db.update("update account_mail_realm set realm=? where id=1",realm);
            assertThatThrownBy(()->new LegacyDatabaseBoundary(db,tx,"false")).isInstanceOf(IllegalStateException.class);
            assertThat(db.queryForObject("select realm from account_mail_realm where id=1",String.class)).isEqualTo(realm);
        }
        assertThatThrownBy(()->new LegacyDatabaseBoundary(db,tx,"1")).isInstanceOf(IllegalStateException.class);
    }
    @Test void blankDatabaseCannotBeClaimedByBothModes()throws Exception{
        CountDownLatch start=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)){
            var legacy=pool.submit(()->claim(start,()->new LegacyDatabaseBoundary(db,tx,"false")));
            var account=pool.submit(()->claim(start,()->new AccountMailRealm(db,tx,"smtp")));
            start.countDown();assertThat(legacy.get(5,TimeUnit.SECONDS)).isNotEqualTo(account.get(5,TimeUnit.SECONDS));
        }
    }
    boolean claim(CountDownLatch gate,Runnable action)throws InterruptedException{
        gate.await();try{action.run();return true;}catch(IllegalStateException denied){return false;}
    }
}
