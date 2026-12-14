package career.jobs;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(properties={"career.account-mode=true","career.review.enabled=false","career.mailbox-dir=target/context-inbox","spring.datasource.url=jdbc:h2:mem:context-own;MODE=MySQL;DB_CLOSE_DELAY=-1","spring.datasource.username=sa","spring.datasource.password="})
class AccountInterviewContextTest {
    @Autowired AccountInterviewContext context;
    @Autowired JobStore jobs;
    @Autowired InterviewService interviews;
    @Autowired AccountInterviews accountInterviews;
    @Autowired JdbcTemplate db;
    private long account(){return ResumeStore.insert(db,"insert into user_account(email,password_hash,created_at) values(?,'test',0)",UUID.randomUUID()+"@qq.com");}
    private JobStore.Job job(String id,String req){
        String csv=JobFlowTest.header+JobFlowTest.line(id,"Java 后端 "+id,"演示","杭州","intern","",req,"");
        jobs.importBatch(new JobImporter.Metadata("simulated",id,LocalDate.of(2025,1,1),"",false),csv.getBytes(StandardCharsets.UTF_8));
        return context.jobs(id).getFirst();
    }
    @Test void savesAndResumeHistoryCannotCrossAccounts(){
        long a=account(),b=account();var job=job("owner-favorites","Java 技能");
        var sa=context.save(a,job.versionId(),job.batchId());var sb=context.save(b,job.versionId(),job.batchId());
        assertThat(sa.id()).isNotEqualTo(sb.id());assertThat(context.save(a,job.versionId(),job.batchId()).id()).isEqualTo(sa.id());
        context.supplement(a,sa.id(),"私人职责","私人技能");
        assertThat(context.saved(b)).singleElement().satisfies(row->assertThat(row.userRequirements()).isEmpty());
        assertThatThrownBy(()->context.supplement(b,sa.id(),"bad","bad")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->context.unsave(b,sa.id())).isInstanceOf(ResponseStatusException.class);
        var cv=context.append(a,null,"虚构测试简历");assertThat(context.resumes(b).versions()).isEmpty();
        assertThatThrownBy(()->context.resume(b,cv.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->context.append(a,null,"冲突版本")).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->context.selection(b,sb.id(),null,null,cv.id(),null,null)).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->context.selection(a,sb.id(),null,null,cv.id(),null,null)).isInstanceOf(ResponseStatusException.class);
        context.clearResume(b);assertThat(context.resume(a,cv.id()).text()).isEqualTo("虚构测试简历");
        context.unsave(a,sa.id());assertThat(context.saved(a)).isEmpty();assertThat(context.saved(b)).hasSize(1);
    }
    @Test void noFavoriteRequiredAndImmutableSnapshotIsReusedOnlyForSameOwnerAndInputs(){
        long a=account(),b=account();var job=job("owner-freeze","");var cv=context.append(a,null,"虚构公开项目经历");
        assertThatThrownBy(()->context.selection(a,null,job.versionId(),job.batchId(),cv.id(),null,null)).isInstanceOf(ResponseStatusException.class);
        var selection=context.selection(a,null,job.versionId(),job.batchId(),cv.id(),null,"私补 Java 技能");var wb=context.freeze(a,selection);
        assertThat(context.saved(a)).isEmpty();
        assertThatThrownBy(()->context.freeze(b,selection)).isInstanceOf(ResponseStatusException.class);
        var s=interviews.create(wb.id(),new InterviewService.Create("practice",false,false,null));
        assertThat(context.freeze(a,selection).id()).isEqualTo(wb.id());
        assertThat(context.workbenchForSession(a,s.id())).isEqualTo(wb.id());assertThat(context.list(a,"active")).hasSize(1);
        assertThat(context.list(b,"all")).isEmpty();
        assertThatThrownBy(()->context.workbenchForSession(b,s.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->context.ownedWorkbench(b,wb.id())).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(()->db.update("update workbench set owner_id=? where id=?",b,wb.id())).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(()->context.clearResume(a)).isInstanceOf(ResponseStatusException.class);
        assertThat(context.ownedWorkbench(a,wb.id()).jobSnapshot().userRequirements()).isEqualTo("私补 Java 技能");
    }
    @Test void abandonedPreviewsDoNotBlockClearAndExpiredPreviewsAreReapedWithoutTouchingOtherOwners(){
        long a=account(),b=account();var job=job("owner-expiry","Java 开发");
        var first=context.append(a,null,"测试经历 A");var second=context.append(b,null,"测试经历 B");
        var inputA=new AccountInterviews.Selection(null,job.versionId(),job.batchId(),first.id(),null,null,"practice");
        var inputB=new AccountInterviews.Selection(null,job.versionId(),job.batchId(),second.id(),null,null,"practice");
        var abandoned=accountInterviews.preview(a,inputA);var active=accountInterviews.preview(b,inputB);
        assertThat(accountInterviews.preview(b,inputB).workbench().id()).isEqualTo(active.workbench().id());
        context.clearResume(a);
        assertThat(context.resumes(a).versions()).isEmpty(); assertThat(context.resumes(b).versions()).hasSize(1);
        assertThat(db.queryForObject("select count(*) from account_interview_preview where token=?",Long.class,abandoned.previewToken())).isZero();
        var request=new AccountInterviews.Create(abandoned.previewToken(),"test-clear-request",false,false,null);
        assertThatThrownBy(()->accountInterviews.create(a,request)).isInstanceOf(java.util.NoSuchElementException.class);
        db.update("update account_interview_preview set expires_at=0 where user_id=?",b);
        var replacement=accountInterviews.preview(b,inputB);
        assertThat(replacement.workbench().id()).isNotEqualTo(active.workbench().id());
        assertThatThrownBy(()->context.ownedWorkbench(b,active.workbench().id())).isInstanceOf(ResponseStatusException.class);
        var created=accountInterviews.create(b,new AccountInterviews.Create(replacement.previewToken(),"test-saved-request",false,false,null));
        assertThatThrownBy(()->context.clearResume(b)).isInstanceOf(ResponseStatusException.class);
        assertThat(context.workbenchForSession(b,created.session().id())).isEqualTo(replacement.workbench().id());
    }
}
