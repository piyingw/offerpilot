package career.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties={"career.account-mode=true","career.review.enabled=false","career.mailbox-dir=target/account-data-test-inbox","spring.datasource.url=jdbc:h2:mem:accountdata;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password="})
class AccountDataTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired AccountService accounts;
    @Autowired ObjectMapper json;
    private String email(){return UUID.randomUUID()+"@qq.com";}
    private String code(String id)throws Exception{return json.readTree(Files.readString(Path.of("target/account-data-test-inbox",id+".json"))).get("code").asText();}
    @Test void migrationCreatesIndependentAccountAndSessionTables(){
        for(String table : new String[]{"user_account","user_profile","auth_challenge","auth_session"})
            assertThat(jdbc.queryForObject("select count(*) from "+table,Long.class)).isNotNull();
    }
    @Test void profileAndRevocationAreScopedToTheAccount()throws Exception{
        String first=email(),second=email(),pass="ExamplePass123",replacement="NewExamplePass124";
        String id=accounts.challenge(first,"register");
        var a=accounts.register(id,code(id),pass);
        assertThatThrownBy(()->accounts.register(id,code(id),pass)).isInstanceOf(ResponseStatusException.class);
        String otherId=accounts.challenge(second,"register");
        var b=accounts.register(otherId,code(otherId),pass);
        accounts.updateProfile(a.token(),"one","Java","杭州");
        assertThat(accounts.me(b.token()).nickname()).isEmpty();
        var login=accounts.login(first,pass);
        assertThat(login.profile().nickname()).isEqualTo("one");
        assertThat(jdbc.queryForObject("select password_hash from user_account where email=?",String.class,first)).isNotEqualTo(pass);
        assertThat(jdbc.queryForList("select token_hash from auth_session",String.class)).doesNotContain(a.token(),login.token());
        String reset=accounts.challenge(first,"reset");
        accounts.reset(reset,code(reset),replacement);
        assertThatThrownBy(()->accounts.me(a.token())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->accounts.me(login.token())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->accounts.login(first,pass)).isInstanceOf(ResponseStatusException.class);
        assertThat(accounts.login(first,replacement).profile().email()).isEqualTo(first);
        assertThat(accounts.me(b.token()).email()).isEqualTo(second);
        accounts.logout(b.token());
        assertThatThrownBy(()->accounts.me(b.token())).isInstanceOf(ResponseStatusException.class);
    }
    @Test void challengeFailuresAndExpiryCannotBeReplayed()throws Exception{
        String mail=email(),id=accounts.challenge(mail,"register"),right=code(id),wrong=right.equals("000000")?"000001":"000000";
        assertThatThrownBy(()->accounts.challenge(mail,"register")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->accounts.reset(id,right,"NewPass123")).isInstanceOf(ResponseStatusException.class);
        for(int i=0;i<5;i++)assertThatThrownBy(()->accounts.register(id,wrong,"ExamplePass123")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->accounts.register(id,right,"ExamplePass123")).isInstanceOf(ResponseStatusException.class);
        assertThat(jdbc.queryForObject("select attempts from auth_challenge where id=?",Integer.class,id)).isEqualTo(5);
        String expired=accounts.challenge(email(),"register"),expiredCode=code(expired);
        jdbc.update("update auth_challenge set expires_at=0 where id=?",expired);
        assertThatThrownBy(()->accounts.register(expired,expiredCode,"ExamplePass123")).isInstanceOf(ResponseStatusException.class);
        String hidden=accounts.challenge(email(),"reset");
        assertThat(Files.exists(Path.of("target/account-data-test-inbox",hidden+".json"))).isFalse();
    }
}
