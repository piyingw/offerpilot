package career.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class ModelGateway {
    private final RestClient client;
    private final RestClient quick;
    private final Path authFile;
    ModelGateway(@Value("${career.agent-url}") String base, @Value("${career.agent-auth-file:}") String configuredFile) {
        URI uri=URI.create(base);
        if (!"http".equals(uri.getScheme()) || !Set.of("127.0.0.1","localhost","[::1]").contains(uri.getHost()==null?"":uri.getHost()) || uri.getUserInfo()!=null) {
            throw new IllegalArgumentException("CAREER_AGENT_URL 必须指向本机 Agent");
        }
        var cwd=Path.of("").toAbsolutePath().normalize();
        var project=(cwd.getFileName()!=null&&"backend".equals(cwd.getFileName().toString()))?cwd.getParent():cwd;
        authFile=configuredFile.isBlank()?project.resolve(".secrets/agent-internal-token.txt"):Path.of(configuredFile);
        var factory=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(52));
        client=RestClient.builder().baseUrl(base).requestFactory(factory).build();
        var fast=new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(1)).build());
        fast.setReadTimeout(Duration.ofSeconds(2));
        quick=RestClient.builder().baseUrl(base).requestFactory(fast).build();
    }
    JsonNode quickRequest(String path,Object input){return request(quick,path,input);}
    JsonNode request(String path,Object input){return request(client,path,input);}
    private JsonNode request(RestClient client,String path,Object input) {
        try {
            return client.post().uri(path).contentType(MediaType.APPLICATION_JSON).header("X-Career-Agent-Token", readToken()).body(input).retrieve().body(JsonNode.class);
        } catch(RestClientResponseException ex) {
            int code=ex.getStatusCode().value();
            if(code==403) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Java 与本地 Agent 的内部令牌不一致，本次未发送资料。");
            // Only the local Agent emits this fixed-length, sanitized error response. Never return provider bodies or request text.
            JsonNode body;
            try { body=ex.getResponseBodyAs(JsonNode.class); } catch(RestClientException | IllegalStateException e){body=null;}
            String detail=body==null?"":body.path("detail").asText();
            if (Set.of(502,503,504).contains(code) && !detail.isBlank() && detail.length()<=200) {
                throw new ResponseStatusException(HttpStatus.valueOf(code),detail);
            }
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"模型服务未生成可用结果，未保存。");
        } catch(RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,"无法访问本地 Agent 或请求超时，未保存结果。");
        }
    }
    private String readToken(){
        try(var source=Files.newInputStream(authFile)){
            var token=new String(source.readNBytes(129),StandardCharsets.US_ASCII).strip();
            if(token.matches("[A-Za-z0-9_-]{43}"))return token;
        }catch(IOException ignored){ /* no relative or absolute secret path in responses */ }
        throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"请按 README 初始化本地 Agent 内部令牌，本次未发送资料。");
    }
}
