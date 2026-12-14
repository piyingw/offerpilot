package career.jobs;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
class InterviewStore {
    static final int MAIN_LIMIT=4, FOLLOW_LIMIT=2;
    static final String NEEDS="needs_question", AWAITING="awaiting_answer", FINISHED="finished";
    private final JdbcTemplate jdbc;
    InterviewStore(JdbcTemplate jdbc){ this.jdbc=jdbc; }
    record Summary(long id,long workbenchId,String mode,String state,long revision,Instant createdAt) {}
    record Turn(int number,String kind,String question,String disposition,String answer,String modelMode,String modelId,String toolUsed) {}
    record Session(long id,long workbenchId,String mode,String state,long revision,Instant createdAt,List<Turn> turns,Focus focus) {}
    record Question(String kind,String question,String modelMode,String modelId,String toolUsed) {}
    record Focus(String reviewId,String suggestionId,String title,long sourceSessionId,String previewTitle) {}
    record Answer(Long expectedRevision,int number,String requestKey,String answer,boolean skip,boolean allowAnswerDisclosure) {}
    private record SavedAnswer(int number,String answer,String disposition) {}

    List<Summary> list(long workbench) {
        return jdbc.query("select * from interview_session where workbench_id=? order by id desc",
            (r,i)->new Summary(r.getLong("id"),r.getLong("workbench_id"),r.getString("mode"),r.getString("state"),r.getLong("revision"),r.getTimestamp("created_at").toInstant()),workbench);
    }
    private Session read(long workbench,long id,boolean lock){
        var summary=jdbc.query("select * from interview_session where id=? and workbench_id=?"+(lock?" for update":""),
            (r,i)->new Summary(r.getLong("id"),r.getLong("workbench_id"),r.getString("mode"),r.getString("state"),r.getLong("revision"),r.getTimestamp("created_at").toInstant()),id,workbench)
            .stream().findFirst().orElseThrow(()->new NoSuchElementException("面试会话不存在"));
        var turns=jdbc.query("select * from interview_turn where session_id=? order by turn_no",
            (r,i)->new Turn(r.getInt("turn_no"),r.getString("kind"),r.getString("question"),r.getString("disposition"),r.getString("answer"),r.getString("model_mode"),r.getString("model_id"),r.getString("tool_used")),id);
        var focus=jdbc.query("""
            select r.id,t.suggestion_id,t.title,r.session_id from interview_session s
            join interview_learning_task t on t.review_id=s.focus_review_id and t.suggestion_id=s.focus_suggestion_id
            join interview_review r on r.id=t.review_id and r.state='completed'
            where s.id=? and s.workbench_id=?
            """,this::focusRow,id,workbench).stream().findFirst().orElse(null);
        return new Session(id,workbench,summary.mode(),summary.state(),summary.revision(),summary.createdAt(),turns,focus);
    }
    private Focus focusRow(java.sql.ResultSet r,int i) throws java.sql.SQLException {
        return new Focus(r.getString(1),r.getString(2),r.getString(3),r.getLong(4),M2Inputs.mask(r.getString(3)));
    }
    List<Focus> focuses(long workbench){
        return jdbc.query("""
            select r.id,t.suggestion_id,t.title,r.session_id from interview_session s
            join interview_review r on r.session_id=s.id and r.state='completed'
            join interview_learning_task t on t.review_id=r.id
            where s.workbench_id=? order by r.created_at desc,t.suggestion_id limit 30
            """,this::focusRow,workbench);
    }
    @Transactional(readOnly=true,isolation=Isolation.REPEATABLE_READ)
    public Session get(long workbench,long id){ return read(workbench,id,false); }
    @Transactional
    public Session create(long workbench,String mode,Focus focus) {
        long id=ResumeStore.insert(jdbc,"insert into interview_session(workbench_id,mode,state,focus_review_id,focus_suggestion_id) values(?,?,?,?,?)",
            workbench,mode,NEEDS,focus==null?null:focus.reviewId(),focus==null?null:focus.suggestionId());
        return read(workbench,id,false);
    }
    static void current(Session session,Long revision,String required){
        if(revision==null||revision<0)throw new IllegalArgumentException("缺少有效的面试进度版本。");
        if(session.revision()!=revision || (required!=null&&!required.equals(session.state())))throw conflict();
    }
    static ResponseStatusException conflict(){ return new ResponseStatusException(CONFLICT,"面试状态已变化，请重新读取后继续。"); }
    private void advance(long id,String state){jdbc.update("update interview_session set state=?,revision=revision+1 where id=?",state,id);}
    static long mainCount(Session session){return session.turns().stream().filter(t->"main".equals(t.kind())).count();}
    static boolean mayFollow(Session session){
        return !session.turns().isEmpty() && "main".equals(session.turns().getLast().kind()) && "answered".equals(session.turns().getLast().disposition()) &&
            session.turns().stream().filter(t->"follow_up".equals(t.kind())).count()<FOLLOW_LIMIT;
    }
    @Transactional
    public Session addQuestion(long workbench,long id,Long revision,Question question){
        var s=read(workbench,id,true);
        current(s,revision,NEEDS);
        jdbc.update("insert into interview_turn(session_id,turn_no,kind,question,disposition,model_mode,model_id,tool_used) values(?,?,?,?,?,?,?,?)",
            id,s.turns().size()+1,question.kind(),question.question(),"pending",question.modelMode(),question.modelId(),question.toolUsed());
        advance(id,AWAITING);
        return read(workbench,id,false);
    }
    static String validAnswer(String raw,boolean skip){
        String text=raw==null?"":raw.strip();
        if(skip ? !text.isEmpty() : text.isEmpty() || text.length()>3000)
            throw new IllegalArgumentException("请输入 1–3000 字的回答；跳过时不提交文本。");
        return text;
    }
    @Transactional
    public Session answer(long workbench,long id,Answer input){
        if(input.requestKey()==null||!input.requestKey().matches("[a-zA-Z0-9_-]{8,80}")||input.number()<1)
            throw new IllegalArgumentException("提交标识或题号无效。");
        String text=validAnswer(input.answer(),input.skip());
        var s=read(workbench,id,true);
        if("deepseek".equals(s.mode())&&!input.skip())M2Inputs.requireConsent(input.allowAnswerDisclosure());
        var recorded=jdbc.query("select turn_no,answer,disposition from interview_turn where session_id=? and request_key=?",
            (r,i)->new SavedAnswer(r.getInt(1),r.getString(2),r.getString(3)),id,input.requestKey());
        String outcome=input.skip()?"skipped":"answered";
        String answer=input.skip()?null:text;
        if(!recorded.isEmpty()){
            var saved=recorded.getFirst();
            if(saved.number()!=input.number()||!Objects.equals(saved.answer(),answer)||!saved.disposition().equals(outcome))throw conflict();
            return s;
        }
        current(s,input.expectedRevision(),AWAITING);
        if(s.turns().isEmpty()||s.turns().getLast().number()!=input.number())throw conflict();
        jdbc.update("update interview_turn set answer=?,disposition=?,request_key=?,draft_text=null where session_id=? and turn_no=?",
            answer,outcome,input.requestKey(),id,input.number());
        advance(id,mainCount(s)>=MAIN_LIMIT?FINISHED:NEEDS);
        return read(workbench,id,false);
    }
    @Transactional
    public Session finish(long workbench,long id,Long revision){
        var s=read(workbench,id,true);
        if(FINISHED.equals(s.state()))return s;
        current(s,revision,null);
        jdbc.update("update interview_turn set disposition='unanswered',draft_text=null where session_id=? and disposition='pending'",id);
        advance(id,FINISHED);
        return read(workbench,id,false);
    }
}
