package career.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.Message;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

class AccountSmtpTest {
    @TempDir Path temporary;
    @Test void explicitSmtpOnlyUsesEncryptedAuthenticatedQqEndpoint(){
        var settings=QqSmtpDelivery.settings();
        assertThat(QqSmtpDelivery.HOST).isEqualTo("smtp.qq.com");
        assertThat(QqSmtpDelivery.PORT).isEqualTo(465);
        assertThat(settings.getProperty("mail.smtps.auth")).isEqualTo("true");
        assertThat(settings.getProperty("mail.smtps.ssl.enable")).isEqualTo("true");
        assertThat(settings.getProperty("mail.smtps.ssl.checkserveridentity")).isEqualTo("true");
        assertThat(settings).doesNotContainKey("mail.smtps.ssl.trust");
        for(String timeout:new String[]{"connectiontimeout","timeout","writetimeout"})
            assertThat(Integer.parseInt(settings.getProperty("mail.smtps."+timeout))).isBetween(1000,10000);
        assertThat(settings.getProperty("mail.debug")).isEqualTo("false");
    }
    @Test void envelopesAndChineseContentAreScopedToTheRequestWithoutSending()throws Exception{
        Path secret=Files.writeString(temporary.resolve("test-only.txt"),"testfixtureonlyx");
        var smtp=new QqSmtpDelivery("sender@qq.com",secret.toString());
        for(var purpose: new String[]{"register","reset"}){
            var message=smtp.message(new AccountMailDelivery.Notice("synthetic","recipient@qq.com",purpose,"000123","unused"));
            assertThat(message.getFrom()[0].toString()).isEqualTo("sender@qq.com");
            assertThat(message.getRecipients(Message.RecipientType.TO)[0].toString()).isEqualTo("recipient@qq.com");
            assertThat(message.getAllRecipients()).hasSize(1);
            assertThat(message.getSubject()).contains(purpose.equals("register")?"注册":"重置").doesNotContain("000123");
            assertThat(message.getContent().toString()).contains("000123","10 分钟").doesNotContain("testfixtureonlyx");
        }
    }
    @Test void missingOrMalformedSmtpConfigurationNeverFallsBackToLocal()throws Exception{
        var cfg=new AccountMailConfiguration(); var json=new ObjectMapper();
        Path mailbox=temporary.resolve("unused"),secret=Files.writeString(temporary.resolve("auth.txt"),"invalid fixture contents");
        assertThatThrownBy(()->cfg.delivery(json,"smpt",mailbox.toString(),"","" )).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->cfg.delivery(json,"smtp",mailbox.toString(),"",secret.toString())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->cfg.delivery(json,"smtp",mailbox.toString(),"sender@qq.com",temporary.resolve("missing").toString())).isInstanceOf(IllegalArgumentException.class);
        var smtp=cfg.delivery(json,"smtp",mailbox.toString(),"sender@qq.com",secret.toString());
        assertThatThrownBy(()->smtp.send(new AccountMailDelivery.Notice("synthetic","recipient@qq.com","reset","000123","unused")))
            .isInstanceOf(ResponseStatusException.class).hasMessageContaining("503").hasMessageNotContaining("000123").hasMessageNotContaining("invalid fixture contents");
        assertThat(mailbox).doesNotExist();
    }
}
