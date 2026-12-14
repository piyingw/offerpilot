package career.jobs;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountInterviews {
    record Selection(Long savedId,Long versionId,Long batchId,long resumeVersionId,String responsibilities,String requirements,String mode) {}
    record Preview(String previewToken,Instant expiresAt,M2Inputs disclosure,WorkbenchStore.Detail workbench,List<InterviewStore.Focus> focusOptions) {}
    record Create(String previewToken,String requestKey,boolean allowProvider,boolean allowJobDisclosure,InterviewService.FocusSelection focus) {}
    record Draft(Long expectedRevision,int number,String answer) {}
    record Detail(@JsonUnwrapped InterviewStore.Session session,WorkbenchStore.Detail workbench,String draft) {}
    private record Ticket(long workbench,String mode,long expires,String command,Long session) {}
    private final AccountInterviewContext context;
    private final WorkbenchStore workbenches;
    private final InterviewService service;
    private final InterviewStore store;
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final Clock clock;
    AccountInterviews(AccountInterviewContext context,WorkbenchStore workbenches,InterviewService service,InterviewStore store,JdbcTemplate db,ObjectMapper json,Clock clock){
        this.context=context;this.workbenches=workbenches;this.service=service;this.store=store;this.db=db;this.json=json;this.clock=clock;
    }
    @Transactional
    public Preview preview(long owner,Selection input){
        if(!"practice".equals(input.mode())&&!"deepseek".equals(input.mode()))throw new IllegalArgumentException("面试模式无效。");
        var selected=context.selection(owner,input.savedId(),input.versionId(),input.batchId(),input.resumeVersionId(),input.responsibilities(),input.requirements());
        var disclosure="deepseek".equals(input.mode())?M2Inputs.from(selected):null;
        var workbench=context.freeze(owner,selected);
        String token=UUID.randomUUID().toString();Instant expires=clock.instant().plusSeconds(600);
        db.update("delete from account_interview_preview where expires_at<=? and session_id is null",clock.millis());
        db.update("insert into account_interview_preview(token,user_id,workbench_id,mode,expires_at) values(?,?,?,?,?)",token,owner,workbench.id(),input.mode(),expires.toEpochMilli());
        return new Preview(token,expires,disclosure,workbench,service.focuses(workbench.id()));
    }
    @Transactional
    public Detail create(long owner,Create input){
        if(input.previewToken()==null||input.previewToken().length()!=36||input.requestKey()==null||!input.requestKey().matches("[a-zA-Z0-9_-]{8,80}"))throw new IllegalArgumentException("创建标识无效，请重新确认本场输入。");
        db.queryForObject("select id from user_account where id=? for update",Long.class,owner);
        var ticket=db.query("select workbench_id,mode,expires_at,command_json,session_id from account_interview_preview where token=? and user_id=? for update",
            (r,i)->new Ticket(r.getLong(1),r.getString(2),r.getLong(3),r.getString(4),r.getObject(5,Long.class)),input.previewToken(),owner).stream().findFirst().orElseThrow(()->new NoSuchElementException("开练预览不存在。"));
        String command=WorkbenchStore.encode(json,input);
        if(ticket.session()!=null){
            if(!command.equals(ticket.command()))throw InterviewStore.conflict();
            return detail(owner,ticket.session());
        }
        if(ticket.expires()<=clock.millis())throw new ResponseStatusException(CONFLICT,"开练预览已过期，请重新确认。");
        if(!db.queryForList("select token from account_interview_preview where user_id=? and request_key=? for update",String.class,owner,input.requestKey()).isEmpty())throw InterviewStore.conflict();
        var session=service.create(ticket.workbench(),new InterviewService.Create(ticket.mode(),input.allowProvider(),input.allowJobDisclosure(),input.focus()));
        db.update("update account_interview_preview set command_json=?,request_key=?,session_id=? where token=?",command,input.requestKey(),session.id(),input.previewToken());
        return view(session);
    }
    @Transactional(readOnly=true)
    public Detail detail(long owner,long session){return view(store.get(context.workbenchForSession(owner,session),session));}
    Detail view(InterviewStore.Session session){
        String draft="";
        if(InterviewStore.AWAITING.equals(session.state())&&!session.turns().isEmpty()){
            var value=db.queryForObject("select draft_text from interview_turn where session_id=? and turn_no=?",String.class,session.id(),session.turns().getLast().number());
            if(value!=null)draft=value;
        }
        return new Detail(session,workbenches.get(session.workbenchId()),draft);
    }
    @Transactional
    public Detail draft(long owner,long session,Draft input){
        long wb=context.workbenchForSession(owner,session);
        if(input.expectedRevision()==null||input.number()<1||input.answer()==null||input.answer().length()>3000)throw new IllegalArgumentException("草稿或进度无效。");
        if(db.update("update interview_session set revision=revision+1 where id=? and workbench_id=? and state='awaiting_answer' and revision=?",session,wb,input.expectedRevision())!=1)throw InterviewStore.conflict();
        if(db.update("update interview_turn set draft_text=? where session_id=? and turn_no=? and disposition='pending'",input.answer(),session,input.number())!=1)throw InterviewStore.conflict();
        return view(store.get(wb,session));
    }
}
