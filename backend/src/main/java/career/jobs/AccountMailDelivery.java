package career.jobs;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.Properties;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE;

interface AccountMailDelivery {
    record Notice(String challengeId,String email,String purpose,String code,String expiresAt) {}
    void send(Notice mail);
}

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountMailConfiguration {
    @Bean AccountMailDelivery delivery(ObjectMapper json,@Value("${career.mail.mode:local}") String mode,
            @Value("${career.mailbox-dir:${CAREER_MAILBOX_DIR:}}") String directory,
            @Value("${career.mail.smtp-sender:}") String sender,@Value("${career.mail.smtp-auth-file:}") String authFile){
        return switch(mode){
            case "local" -> {
                if(directory.isBlank())throw new IllegalArgumentException("账号测试模式必须指定独立的本地收件箱目录 CAREER_MAILBOX_DIR");
                Path mailbox=Path.of(directory).toAbsolutePath().normalize();
                yield mail->{
                    try {
                        Files.createDirectories(mailbox);
                        Path temp=Files.createTempFile(mailbox,".pending-",".tmp");
                        try {
                            Files.write(temp,json.writeValueAsBytes(mail));
                            Files.move(temp,mailbox.resolve(mail.challengeId()+".json"),StandardCopyOption.ATOMIC_MOVE);
                        } finally {Files.deleteIfExists(temp);}
                    } catch(IOException e){throw new ResponseStatusException(SERVICE_UNAVAILABLE,"本地测试邮箱暂不可用，请稍后再试");}
                };
            }
            case "smtp" -> new QqSmtpDelivery(sender,authFile);
            default -> throw new IllegalArgumentException("CAREER_MAIL_MODE 必须为 local 或 smtp");
        };
    }
}

final class QqSmtpDelivery implements AccountMailDelivery {
    static final String HOST="smtp.qq.com";
    static final int PORT=465;
    private final String sender;
    private final Path authFile;
    private final Session session;

    QqSmtpDelivery(String sender,String authFile){
        if(!sender.matches("(?i)[a-z0-9](?:[a-z0-9._+-]{0,62}[a-z0-9])?@qq\\.com")||sender.contains(".."))
            throw new IllegalArgumentException("真实邮箱模式必须配置发件 QQ 邮箱 CAREER_SMTP_SENDER");
        if(authFile.isBlank())throw new IllegalArgumentException("缺少 SMTP 授权码文件配置");
        this.sender=sender;
        this.authFile=Path.of(authFile);
        if(!this.authFile.isAbsolute() || !Files.isRegularFile(this.authFile,LinkOption.NOFOLLOW_LINKS))
            throw new IllegalArgumentException("SMTP 授权码必须存于独立的本地文件（绝对路径）");
        this.session=Session.getInstance(settings());
    }
    static Properties settings(){
        Properties properties=new Properties();
        properties.setProperty("mail.smtps.auth","true");
        properties.setProperty("mail.smtps.ssl.enable","true");
        properties.setProperty("mail.smtps.ssl.checkserveridentity","true");
        properties.setProperty("mail.smtps.ssl.protocols","TLSv1.3 TLSv1.2");
        properties.setProperty("mail.smtps.connectiontimeout","5000");
        properties.setProperty("mail.smtps.timeout","7000");
        properties.setProperty("mail.smtps.writetimeout","7000");
        properties.setProperty("mail.smtps.quitwait","false");
        properties.setProperty("mail.debug","false");
        return properties;
    }
    MimeMessage message(Notice mail)throws MessagingException {
        MimeMessage message=new MimeMessage(session);
        message.setFrom(new InternetAddress(sender,true));
        message.setRecipient(Message.RecipientType.TO,new InternetAddress(mail.email(),true));
        String purpose="register".equals(mail.purpose())?"注册账号":"重置密码";
        message.setSubject("OfferPilot · "+purpose+"验证码","UTF-8");
        message.setText("你正在 OfferPilot "+purpose+"。本次验证码为："+mail.code()+"。\n验证码在 10 分钟内有效，请不要转发给他人。若非本人操作，请忽略此邮件。","UTF-8");
        message.saveChanges();
        return message;
    }
    public void send(Notice mail){
        try {
            String credential;
            try(var stream=Files.newInputStream(authFile,LinkOption.NOFOLLOW_LINKS)){
                byte[] bytes=stream.readNBytes(257);
                credential=new String(bytes,StandardCharsets.UTF_8).strip();
                if(bytes.length>256 || !credential.matches("[A-Za-z0-9]{12,64}"))throw new IOException();
            }
            MimeMessage message=message(mail);
            try(Transport transport=session.getTransport("smtps")){
                transport.connect(HOST,PORT,sender,credential);
                transport.sendMessage(message,message.getAllRecipients());
            }
        }catch(IOException|MessagingException ex){throw new ResponseStatusException(SERVICE_UNAVAILABLE,"验证码邮件暂时无法发送，请稍后重试");}
    }
}
