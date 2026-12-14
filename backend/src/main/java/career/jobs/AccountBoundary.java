package career.jobs;

import java.io.IOException;
import java.net.URI;
import java.util.Set;
import java.util.regex.Pattern;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountBoundary extends OncePerRequestFilter {
    private static final Set<String> ENDPOINTS=Set.of("/api/me","/api/me/profile","/api/auth/login","/api/auth/register",
        "/api/auth/challenges","/api/auth/reset-password","/api/auth/logout");
    @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain) throws ServletException,IOException {
        res.setHeader("X-Content-Type-Options","nosniff");res.setHeader("X-Frame-Options","DENY");
        String path=req.getRequestURI();String method=req.getMethod();
        if(!Set.of("localhost","127.0.0.1","[::1]","::1").contains(req.getServerName())){deny(res,403,"仅允许本机访问");return;}
        if(!ENDPOINTS.contains(path)&&!INTERVIEW_PATH.matcher(path).matches()&&!PROGRESS_PATH.matcher(path).matches()&&!PREPARATION_PATH.matcher(path).matches()&&!SELECTION_PATH.matcher(path).matches()){
            if((method.equals("GET")||method.equals("HEAD")) && (path.equals("/")||path.equals("/index.html")||path.matches("/assets/[a-zA-Z0-9_-]+\\.(?:css|js|svg)")))chain.doFilter(req,res);
            else deny(res,404,"此入口不在账号版开放范围内");
            return;
        }
        res.setHeader("Cache-Control","no-store");
        if(!method.equals("GET")&&!method.equals("HEAD")){
            if(!"1".equals(req.getHeader("X-Career-Local"))||"cross-site".equals(req.getHeader("Sec-Fetch-Site"))||!sameOrigin(req)){
                deny(res,403,"请从本地账号页面操作");return;
            }
            long limit=path.equals("/api/account/resume/versions")?512_000:65_536;
            if(req.getContentLengthLong()>(ENDPOINTS.contains(path)?16384:limit)){deny(res,413,"请求过大");return;}
            if(req.getContentType()==null||!req.getContentType().split(";",2)[0].trim().equalsIgnoreCase("application/json")){
                deny(res,415,"需要 JSON 请求");return;
            }
        }
        chain.doFilter(req,res);
    }
    private static final Pattern INTERVIEW_PATH=Pattern.compile("/api/(?:interview-previews|interviews(?:/[1-9][0-9]*(?:/(?:context|draft|next|answers|answer-disclosure|finish|review(?:/(?:disclosure|retry|decision))?))?)?)");
    private static final Pattern PREPARATION_PATH=Pattern.compile("/api/account/(?:learning-tasks|workbenches(?:/[1-9][0-9]*(?:/(?:disclosure|gap|materials(?:/(?:[1-9][0-9]*|preview(?:/[a-zA-Z0-9-]{1,64})?))?))?)?)");
    private static final Pattern PROGRESS_PATH=Pattern.compile("/api/account/(?:growth/(?:sources|plans(?:/[1-9][0-9]*)?)|applications(?:/material-options|/[1-9][0-9]*(?:/stage)?)?)");
    private static final Pattern SELECTION_PATH=Pattern.compile("/api/account/(?:jobs|saved(?:/[1-9][0-9]*(?:/jd)?)?|resume(?:/versions(?:/[1-9][0-9]*)?)?)");
    private static boolean sameOrigin(HttpServletRequest req){
        String origin=req.getHeader("Origin");if(origin==null)return true;
        try{
            URI uri=URI.create(origin);int port=uri.getPort()<0?("https".equals(uri.getScheme())?443:80):uri.getPort();
            return req.getScheme().equals(uri.getScheme())&&req.getServerName().equalsIgnoreCase(uri.getHost())&&port==req.getServerPort()
                &&uri.getUserInfo()==null&&uri.getRawQuery()==null&&uri.getFragment()==null&&"".equals(uri.getRawPath());
        }catch(IllegalArgumentException e){return false;}
    }
    private static void deny(HttpServletResponse res,int status,String message)throws IOException{
        res.setStatus(status);res.setHeader("Cache-Control","no-store");res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"error\":\""+message+"\"}");
    }
}
