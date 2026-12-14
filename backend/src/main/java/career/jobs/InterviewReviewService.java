package career.jobs;

import java.util.List;
import java.util.Map;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@Service
class InterviewReviewService {
    private final InterviewStore interviews;
    private final WorkbenchStore workbenches;
    private final InterviewReviewStore reviews;
    private final ModelGateway agent;
    InterviewReviewService(InterviewStore interviews,WorkbenchStore workbenches,InterviewReviewStore reviews,ModelGateway agent){
        this.interviews=interviews;this.workbenches=workbenches;this.reviews=reviews;this.agent=agent;
    }
    record Start(String mode,boolean allowProvider,boolean allowJobDisclosure){}
    static String path(String id,String action){return "/m3/review/"+id+"/"+action;}

    InterviewReviewStore.Snapshot snapshot(long wb,long session,String mode,boolean allowJobDisclosure){
        if(!List.of("practice","deepseek").contains(mode!=null?mode:""))throw new IllegalArgumentException("请选择本地或 DeepSeek 复盘。");
        var interview=interviews.get(wb,session);
        if(!InterviewStore.FINISHED.equals(interview.state()))throw new ResponseStatusException(CONFLICT,"请先结束本场面试。");
        var answers=interview.turns().stream().filter(t->"answered".equals(t.disposition()))
            .map(t->new InterviewReviewStore.Answer(t.number(),M2Inputs.mask(t.question()),M2Inputs.mask(t.answer()))).toList();
        if(answers.isEmpty())throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"至少保存一条有效回答才能复盘。");
        if("practice".equals(mode))return new InterviewReviewStore.Snapshot(mode,answers,List.of());
        var detail=workbenches.get(wb);
        M2Inputs.requireJobPermission(detail,allowJobDisclosure);
        var requirements=M2Inputs.from(detail).jdFragments().stream()
            .map(f->new InterviewReviewStore.JD(f.id(),f.text())).toList();
        return new InterviewReviewStore.Snapshot(mode,answers,requirements);
    }
    InterviewReviewStore.View start(long wb,long session,Start request){
        if("deepseek".equals(request.mode()))M2Inputs.requireConsent(request.allowProvider());
        return reviews.start(wb,session,snapshot(wb,session,request.mode(),request.allowJobDisclosure()));
    }
    InterviewReviewStore.View get(long wb,long session){
        interviews.get(wb,session);
        var row=reviews.forSession(wb,session);
        if(row==null)return null;
        var view=reviews.view(row);
        if(("running".equals(row.state())||"recoverable".equals(row.state()))&&!view.decisionPending()){
            try{
                var progress=agent.quickRequest(path(row.id(),"status"),Map.of());
                if(progress!=null&&progress.has("done"))return new InterviewReviewStore.View(view.id(),view.mode(),view.state(),view.revision(),progress,view.error(),view.tasks(),false);
            }catch(RuntimeException ignored){ /* persisted business status remains readable when the Agent is down */ }
        }
        return view;
    }

    @Scheduled(fixedDelayString="${career.review.poll-ms:1000}")
    void tick(){
        if(!enabled)return;
        var row=reviews.claim();
        if(row!=null){
            try{
                if(row.graphVersion()!=1)throw new IllegalStateException("Unsupported checkpoint version");
                var result=row.decision()==null?agent.request(path(row.id(),"run"),Map.of("snapshot",row.snapshot(),"allowProvider","deepseek".equals(row.mode()))):
                    agent.request(path(row.id(),"decide"),Map.of("selected",row.decision()));
                if(result==null)throw new IllegalStateException("Missing review result");
                reviews.apply(row,result);
            }catch(RuntimeException exception){
                reviews.fail(row,row.decision()==null?"复盘未完成；检查 Agent 后可从原运行重试。":"决议已保存；恢复后继续写入，不必重新确认。");
            }
        }
        for(var id:reviews.cleanup()){
            try{if(agent.quickRequest(path(id,"purge"),Map.of()).path("removed").asBoolean())reviews.cleared(id);}
            catch(RuntimeException ignored){break;}
        }
    }
    @org.springframework.beans.factory.annotation.Value("${career.review.enabled:true}")
    private boolean enabled;
}
