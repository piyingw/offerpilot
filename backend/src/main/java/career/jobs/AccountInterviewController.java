package career.jobs;

import java.util.Map;
import java.util.NoSuchElementException;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

@RestController
@RequestMapping("/api")
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountInterviewController {
    private final AccountInterviewContext context;
    private final AccountInterviews interviews;
    private final InterviewService questions;
    private final InterviewStore turns;
    private final InterviewReviewService reviews;
    private final InterviewReviewStore decisions;
    AccountInterviewController(AccountInterviewContext context,AccountInterviews interviews,InterviewService questions,InterviewStore turns,InterviewReviewService reviews,InterviewReviewStore decisions){
        this.context=context;this.interviews=interviews;this.questions=questions;this.turns=turns;this.reviews=reviews;this.decisions=decisions;
    }
    private long wb(String token,long id){return context.workbenchForSession(context.owner(token),id);}
    @GetMapping("/account/learning-tasks") Object tasks(@CookieValue(name=AccountController.COOKIE,required=false) String token){return context.tasks(context.owner(token));}
    @GetMapping("/interviews") Object list(@CookieValue(name=AccountController.COOKIE,required=false) String token,@RequestParam(defaultValue="all") String bucket){return context.list(context.owner(token),bucket);}
    @PostMapping("/interview-previews") Object preview(@CookieValue(name=AccountController.COOKIE,required=false) String token,@RequestBody AccountInterviews.Selection input){return interviews.preview(context.owner(token),input);}
    @PostMapping("/interviews") @ResponseStatus(CREATED)
    Object create(@CookieValue(name=AccountController.COOKIE,required=false) String token,@RequestBody AccountInterviews.Create input){return interviews.create(context.owner(token),input);}
    @GetMapping("/interviews/{id}") Object get(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id){return interviews.detail(context.owner(token),id);}
    @GetMapping("/interviews/{id}/context") Object context(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id){long owner=context.owner(token);return context.ownedWorkbench(owner,context.workbenchForSession(owner,id));}
    @GetMapping("/interviews/{id}/draft") Object draft(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id){var detail=interviews.detail(context.owner(token),id);return Map.of("answer",detail.draft(),"revision",detail.session().revision());}
    @PutMapping("/interviews/{id}/draft") Object draft(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody AccountInterviews.Draft input){return interviews.draft(context.owner(token),id,input);}
    @PostMapping("/interviews/{id}/next") Object next(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewController.Progress input){return interviews.view(questions.next(wb(token,id),id,input.expectedRevision()));}
    @PostMapping("/interviews/{id}/answers") Object answer(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewStore.Answer input){return interviews.view(turns.answer(wb(token,id),id,input));}
    @PostMapping("/interviews/{id}/answer-disclosure") Object disclosure(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewController.AnswerPreview input){
        var s=turns.get(wb(token,id),id);
        InterviewStore.current(s,input.expectedRevision(),InterviewStore.AWAITING);
        if(!"deepseek".equals(s.mode())||s.turns().isEmpty()||s.turns().getLast().number()!=input.number())throw InterviewStore.conflict();
        return Map.of("text",M2Inputs.mask(InterviewStore.validAnswer(input.answer(),false)));
    }
    @PostMapping("/interviews/{id}/finish") Object finish(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewController.Progress input){return interviews.view(turns.finish(wb(token,id),id,input.expectedRevision()));}
    @GetMapping("/interviews/{id}/review") Object review(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id){
        var view=reviews.get(wb(token,id),id);return view==null?ResponseEntity.noContent().build():view;
    }
    @GetMapping("/interviews/{id}/review/disclosure") Object reviewDisclosure(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id){return reviews.snapshot(wb(token,id),id,"deepseek",true);}
    @PostMapping("/interviews/{id}/review") @ResponseStatus(ACCEPTED)
    Object start(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewReviewService.Start input){return reviews.start(wb(token,id),id,input);}
    @PostMapping("/interviews/{id}/review/retry") @ResponseStatus(ACCEPTED)
    Object retry(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewReviewController.Revision input){return decisions.retry(wb(token,id),id,input.expectedRevision());}
    @PostMapping("/interviews/{id}/review/decision") @ResponseStatus(ACCEPTED)
    Object decide(@CookieValue(name=AccountController.COOKIE,required=false) String token,@PathVariable long id,@RequestBody InterviewReviewController.Decision input){return decisions.decide(wb(token,id),id,input.expectedRevision(),input.selected());}
    @ExceptionHandler(ResponseStatusException.class) Object error(ResponseStatusException ex){return ResponseEntity.status(ex.getStatusCode()).body(Map.of("error",ex.getReason()==null?"面试操作未完成":ex.getReason()));}
    @ExceptionHandler(NoSuchElementException.class) @ResponseStatus(NOT_FOUND) Object missing(){return Map.of("error","面试资源不存在");}
    @ExceptionHandler(IllegalArgumentException.class) @ResponseStatus(BAD_REQUEST) Object invalid(IllegalArgumentException e){return Map.of("error",e.getMessage()==null?"面试请求无效":e.getMessage());}
}
