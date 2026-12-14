package career.jobs;

import java.util.List;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
class InterviewService {
    private static final List<String> PRACTICE=List.of(
        "请选一个你做过的项目，说明你负责的模块、遇到的一个难点，以及怎么验证解决了它。没有项目时，可以说明你会怎样练习。",
        "某个 MySQL 查询从 50 毫秒变成 2 秒。你会怎样收集证据并缩小排查范围？",
        "怎样为可能被重复提交的 Spring Boot 接口设计幂等处理？请说明一个你会验证的边界情况。",
        "你如何验证一次接口改动没有破坏已有行为？请说出一条正常用例和一条异常用例。"
    );
    private final InterviewStore store;
    private final WorkbenchStore workbenches;
    private final ModelGateway gateway;
    private final ReentrantLock[] generation=IntStream.range(0,64).mapToObj(i->new ReentrantLock()).toArray(ReentrantLock[]::new);
    InterviewService(InterviewStore store,WorkbenchStore workbenches,ModelGateway gateway){
        this.store=store;this.workbenches=workbenches;this.gateway=gateway;
    }
    record FocusSelection(String reviewId,String suggestionId) {}
    record Create(String mode,boolean allowProvider,boolean allowJobDisclosure,FocusSelection focus) {}
    record Recent(int number,String question,String answer,String disposition) {}
    record Prompt(M2Inputs inputs,boolean allowProvider,int nextNumber,int mainAsked,boolean allowFollowUp,List<Recent> recent,String focus) {}
    InterviewStore.Session create(long wb,Create input){
        if(!"practice".equals(input.mode())&&!"deepseek".equals(input.mode()))throw new IllegalArgumentException("请选择固定题或 DeepSeek 面试。");
        var detail=workbenches.get(wb);
        if("deepseek".equals(input.mode())){
            M2Inputs.requireConsent(input.allowProvider());
            M2Inputs.requireJobPermission(detail,input.allowJobDisclosure());
            M2Inputs.from(detail); // Check before creating a session that cannot run with these inputs.
        }
        InterviewStore.Focus focus=null;
        if(input.focus()!=null){
            focus=store.focuses(wb).stream().filter(t->t.reviewId().equals(input.focus().reviewId())&&t.suggestionId().equals(input.focus().suggestionId()))
                .findFirst().orElseThrow(()->new IllegalArgumentException("只可引用此工作台已确认的学习任务。"));
        }
        return store.create(wb,input.mode(),focus);
    }
    List<InterviewStore.Focus> focuses(long wb){workbenches.get(wb);return store.focuses(wb);}
    List<InterviewStore.Summary> list(long wb){workbenches.get(wb);return store.list(wb);}
    InterviewStore.Session next(long wb,long id,Long revision){
        var s=store.get(wb,id);
        InterviewStore.current(s,revision,InterviewStore.NEEDS);
        var lock=generation[Math.floorMod(id,generation.length)];
        if(!lock.tryLock())throw new ResponseStatusException(CONFLICT,"正在生成问题，请稍后读取面试进度。");
        try{
            s=store.get(wb,id);
            InterviewStore.current(s,revision,InterviewStore.NEEDS);
            int main=(int)InterviewStore.mainCount(s);
            if(main>=InterviewStore.MAIN_LIMIT)throw InterviewStore.conflict();
            var question="practice".equals(s.mode())?new InterviewStore.Question("main",practiceQuestion(s,main),"practice","java-basics-v1",null):
                generate(workbenches.get(wb),s,main);
            // No lock/transaction on MySQL is held during the provider call. Finish and competing writes win via revision.
            return store.addQuestion(wb,id,revision,question);
        }finally{lock.unlock();}
    }
    private String practiceQuestion(InterviewStore.Session s,int main){
        return main==0&&s.focus()!=null?"本场复练重点："+s.focus().title()+"。请说明你会怎样完成这项练习，并给出一个检验结果的方法。":PRACTICE.get(main);
    }
    private InterviewStore.Question generate(WorkbenchStore.Detail detail,InterviewStore.Session s,int main){
        var recent=s.turns().stream().skip(Math.max(0,s.turns().size()-2))
            .map(t->new Recent(t.number(),M2Inputs.mask(t.question()),t.answer()==null?null:M2Inputs.mask(t.answer()),t.disposition())).toList();
        boolean mayFollow=InterviewStore.mayFollow(s);
        var result=gateway.request("/m3/question",new Prompt(M2Inputs.from(detail),true,s.turns().size()+1,main,mayFollow,recent,s.focus()==null?null:s.focus().previewTitle()));
        var model=M2Inputs.model(result);
        var kind=M2Inputs.field(result,"kind",16);
        var question=M2Inputs.field(result,"question",600);
        if(!Set.of("main","follow_up").contains(kind)||("follow_up".equals(kind)&&!mayFollow)||
            s.turns().stream().anyMatch(t->t.question().equalsIgnoreCase(question)))throw M2Inputs.bad();
        String tool=null;
        if(result.hasNonNull("toolUsed")){
            tool=M2Inputs.field(result,"toolUsed",32);
            if(!Set.of("get_jd_requirement","get_resume_evidence","get_answer_excerpt").contains(tool))throw M2Inputs.bad();
        }
        return new InterviewStore.Question(kind,question,model.modelMode(),model.modelId(),tool);
    }
}
