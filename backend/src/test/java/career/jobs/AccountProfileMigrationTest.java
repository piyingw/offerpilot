package career.jobs;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import static org.assertj.core.api.Assertions.assertThat;

class AccountProfileMigrationTest {
    @Test void onlyExistingProfilesWithSavedValuesAreBackfilled(){
        var source=new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";MODE=MySQL;DB_CLOSE_DELAY=-1","sa","");
        var db=new JdbcTemplate(source);
        Flyway.configure().dataSource(source).target("9").load().migrate();
        for(int id=1;id<=3;id++)db.update("insert into user_account(id,email,password_hash,created_at) values(?,?,?,?)",id,id+"@qq.com","fixture",1);
        db.update("insert into user_profile(user_id,nickname,target_role,target_city) values(1,'','Java',''),(2,'','','')");
        Flyway.configure().dataSource(source).target("10").load().migrate();
        db.update("insert into user_profile(user_id,nickname,target_role,target_city) values(3,'','','')");
        assertThat(db.queryForList("select profile_completed from user_profile order by user_id",Boolean.class)).containsExactly(true,false,false);
    }
}
