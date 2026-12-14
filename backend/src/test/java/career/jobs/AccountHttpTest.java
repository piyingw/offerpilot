package career.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.Cookie;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"career.account-mode=true","career.review.enabled=false","career.mailbox-dir=target/account-http-test-inbox","spring.datasource.url=jdbc:h2:mem:accounthttp;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password="})
@AutoConfigureMockMvc
class AccountHttpTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    private static final String PASSWORD="LocalTest1234";
    record Challenge(String id,String code) {}
    String mail(){return UUID.randomUUID()+"@qq.com";}
    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request,Map<String,?> value)throws Exception{
        return request.header("X-Career-Local","1").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(value));
    }
    Challenge challenge(String email,String purpose)throws Exception{
        String response=mvc.perform(body(post("/api/auth/challenges"),Map.of("email",email,"purpose",purpose)))
            .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        JsonNode payload=json.readTree(response);
        assertThat(payload.size()).isEqualTo(1);
        String id=payload.get("challengeId").asText();
        JsonNode message=json.readTree(Files.readString(Path.of("target/account-http-test-inbox",UUID.fromString(id)+".json")));
        assertThat(message.get("email").asText()).isEqualTo(email);
        assertThat(message.get("purpose").asText()).isEqualTo(purpose);
        return new Challenge(id,message.get("code").asText());
    }
    MockHttpServletRequestBuilder verified(String path,Challenge challenge,String password)throws Exception{
        return body(post(path),Map.of("challengeId",challenge.id(),"code",challenge.code(),"password",password));
    }
    Cookie cookieOf(MockHttpServletResponse response){
        String header=response.getHeader(HttpHeaders.SET_COOKIE);
        assertThat(header).startsWith("OP_SESSION=").containsIgnoringCase("HttpOnly").containsIgnoringCase("SameSite=").contains("Path=/");
        String token=header.substring("OP_SESSION=".length(),header.indexOf(';'));
        assertThat(token).isNotBlank();
        return new Cookie("OP_SESSION",token);
    }
    Cookie register(String email)throws Exception{return cookieOf(mvc.perform(verified("/api/auth/register",challenge(email,"register"),PASSWORD))
        .andExpect(status().isCreated()).andExpect(jsonPath("$.email").value(email)).andExpect(jsonPath("$.token").doesNotExist())
        .andReturn().getResponse());}

    @Test void completionIsStoredOnlyAfterSuccessfulSaveEvenForEmptyProfile()throws Exception{
        String email=mail();
        Cookie session=cookieOf(mvc.perform(verified("/api/auth/register",challenge(email,"register"),PASSWORD))
            .andExpect(status().isCreated()).andExpect(jsonPath("$.profileCompleted").value(false)).andReturn().getResponse());
        mvc.perform(body(patch("/api/me/profile").cookie(session),Map.of("targetCity","x".repeat(81))))
            .andExpect(status().isBadRequest());
        mvc.perform(body(patch("/api/me/profile").cookie(session),Map.of("profileCompleted",true)))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.profileCompleted").value(false));
        mvc.perform(body(patch("/api/me/profile").cookie(session),Map.of("nickname","","targetCity","","targetRole","")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.profileCompleted").value(true));
        mvc.perform(get("/api/me").cookie(session)).andExpect(jsonPath("$.profileCompleted").value(true));
        mvc.perform(body(post("/api/auth/logout").cookie(session),Map.of())).andExpect(status().isNoContent());
        mvc.perform(body(post("/api/auth/login"),Map.of("email",email,"password",PASSWORD)))
            .andExpect(status().isOk()).andExpect(jsonPath("$.profileCompleted").value(true));
    }

    @Test void registrationProfileAndLogoutStayWithinSession()throws Exception{
        String first=mail(),second=mail();
        mvc.perform(get("/api/me")).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").isString());
        Cookie one=register(first),two=register(second);
        mvc.perform(body(patch("/api/me/profile").cookie(one).header("Origin","http://localhost"),Map.of("nickname","甲","targetRole","后端","targetCity","杭州")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(first)).andExpect(jsonPath("$.nickname").value("甲"));
        mvc.perform(get("/api/me").cookie(two).param("userId","1").header("X-User-Id","1"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.email").value(second)).andExpect(jsonPath("$.nickname").value(""));
        mvc.perform(body(post("/api/auth/logout").cookie(one),Map.of())).andExpect(status().isNoContent());
        mvc.perform(get("/api/me").cookie(one)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").cookie(two)).andExpect(status().isOk());
    }

    @Test void resetRevokesMultipleSessionsAndDoesNotAffectAnotherAccount()throws Exception{
        String email=mail(); Cookie registered=register(email),unrelated=register(mail());
        var login=body(post("/api/auth/login"),Map.of("email",email,"password",PASSWORD));
        Cookie loggedIn=cookieOf(mvc.perform(login).andExpect(status().isOk()).andReturn().getResponse());
        var reset=challenge(email,"reset"); String next="Different1234";
        mvc.perform(verified("/api/auth/reset-password",reset,next)).andExpect(status().isNoContent());
        mvc.perform(verified("/api/auth/reset-password",reset,next)).andExpect(status().isBadRequest());
        for(Cookie stale:List.of(registered,loggedIn))mvc.perform(get("/api/me").cookie(stale)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/me").cookie(unrelated)).andExpect(status().isOk());
        mvc.perform(login).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error").isString());
        mvc.perform(body(post("/api/auth/login"),Map.of("email",email,"password",next))).andExpect(status().isOk());
    }

    @Test void writesRequireMarkerAndRejectDifferentOrigin()throws Exception{
        String email=mail();var payload=Map.of("email",email,"purpose","register");
        mvc.perform(post("/api/auth/challenges").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(payload)))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").isString());
        for(String origin:List.of("http://localhost:9010","https://third.example","null"))
            mvc.perform(body(post("/api/auth/challenges").header("Origin",origin),payload)).andExpect(status().isForbidden());
        mvc.perform(body(post("/api/auth/challenges").header("Origin","http://localhost"),payload)).andExpect(status().isAccepted());
        mvc.perform(body(post("/api/auth/challenges"),payload)).andExpect(status().isTooManyRequests());
    }

    @Test void accountModeDoesNotExposeLegacyUserlessRoutesEvenWithCookie()throws Exception{
        Cookie session=register(mail());
        for(String url:List.of("/api/saved","/api/resume","/api/resume/versions/1","/api/workbenches","/api/workbenches/1/interviews/1/review")){
            mvc.perform(get(url)).andExpect(status().isNotFound());
            mvc.perform(get(url).cookie(session)).andExpect(status().isNotFound());
        }
        mvc.perform(body(post("/internal/jobs/query").cookie(session),Map.of())).andExpect(status().isNotFound());
    }
}
