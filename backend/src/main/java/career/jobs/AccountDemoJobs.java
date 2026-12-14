package career.jobs;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="career.account-mode",havingValue="true")
class AccountDemoJobs {
    @Bean ApplicationRunner accountDemoCatalog(JobStore jobs,@Value("${CAREER_DEMO_JOB_FILE:}") String sample,
            @Value("${CAREER_AUTHORIZED_JOB_FILE:}") String authorized,@Value("${CAREER_AUTHORIZED_JOB_SOURCE:}") String source,
            @Value("${CAREER_AUTHORIZED_JOB_DATE:}") String snapshot,@Value("${CAREER_AUTHORIZED_JOB_RIGHTS:}") String rights,
            @Value("${CAREER_AUTHORIZED_JOB_CONFIRMED:false}") boolean permitted){
        return args->{
            if(!sample.isBlank()) jobs.importBatch(new JobImporter.Metadata("simulated","offerpilot-demo",LocalDate.of(2025,1,1),"虚构岗位，仅供本机练习",false),Files.readAllBytes(Path.of(sample)));
            if(!authorized.isBlank()){
                if(!permitted||source.isBlank()||rights.isBlank()||snapshot.isBlank())throw new IllegalArgumentException("授权文件必须同时指定来源、采集日期、授权说明与确认");
                Path file=Path.of(authorized);
                if(Files.size(file)>JobImporter.MAX_BYTES)throw new IllegalArgumentException("岗位文件超过 2 MiB");
                jobs.importBatch(new JobImporter.Metadata("authorized",source,LocalDate.parse(snapshot),rights,true),Files.readAllBytes(file));
            }
        };
    }
}
