package career.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

record M2Inputs(List<M2Inputs.Fragment> resumeFragments,List<M2Inputs.Fragment> jdFragments) {
    record Fragment(String id,String text,String source) {}
    record Model(String modelMode,String modelId) {}
    private static final Pattern EMAIL=Pattern.compile("(?i)[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(?:\\.[a-z0-9-]+)+");
    private static final Pattern PHONE=Pattern.compile("(?<![0-9])(?:\\+?86[ -]?)?1[3-9][0-9](?:[ -]?[0-9]){8}(?![0-9])");
    private static final Pattern ID=Pattern.compile("(?i)(?<![0-9])[0-9]{17}[0-9X](?![0-9])");
    static M2Inputs from(WorkbenchStore.Detail detail) {
        var resume=new ArrayList<Fragment>(); var jd=new ArrayList<Fragment>();
        var saved=detail.jobSnapshot(); var row=saved.job().row();
        append(resume,"R","resume",detail.resume().text());
        append(jd,"J","responsibilities",row.responsibilities());
        append(jd,"J","requirements",row.requirements());
        append(jd,"J","user_responsibilities",saved.userResponsibilities());
        append(jd,"J","user_requirements",saved.userRequirements());
        if (resume.isEmpty() || jd.isEmpty() || resume.size()>200 || jd.size()>200) {
            throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"输入没有可分析文本或片段超过 200，请缩短后建立新的工作台。");
        }
        return new M2Inputs(List.copyOf(resume),List.copyOf(jd));
    }
    private static void append(List<Fragment> values,String prefix,String source,String input) {
        String masked=EMAIL.matcher(input).replaceAll("[邮箱已隐藏]");
        masked=PHONE.matcher(masked).replaceAll("[手机号已隐藏]");
        masked=ID.matcher(masked).replaceAll("[证件号已隐藏]");
        for (String fragment:masked.split("\\R|(?<=[。！？；])")) {
            String text=fragment.strip();
            if (WorkbenchStore.meaningful(text)) values.add(new Fragment(prefix+(values.size()+1),text,source));
        }
    }
    Map<String,Fragment> resume() {return index(resumeFragments);}
    Map<String,Fragment> jd() {return index(jdFragments);}
    private static Map<String,Fragment> index(List<Fragment> fragments) {
        return fragments.stream().collect(Collectors.toMap(Fragment::id,Function.identity()));
    }
    static void requireConsent(boolean affirm) {
        if (!affirm) throw new IllegalArgumentException("请先明确同意将本次资料发送给 DeepSeek。");
    }
    static void requireJobPermission(WorkbenchStore.Detail detail,boolean allowJobDisclosure){
        if ("authorized".equals(detail.jobSnapshot().job().kind()) && !allowJobDisclosure){
            throw new ResponseStatusException(FORBIDDEN,"该授权岗位只登记了本地使用。需另行确认岗位来源允许向 DeepSeek 提交此 JD。");
        }
    }
    static String field(JsonNode item,String key,int max) {
        if(item==null||!item.path(key).isTextual()) throw bad();
        String value=item.path(key).asText().strip();
        if(value.isEmpty()||value.length()>max) throw bad(); return value;
    }
    static Model model(JsonNode item) {
        String mode=field(item,"modelMode",20);
        if(!Set.of("deepseek","fixture").contains(mode))throw bad();
        return new Model(mode,field(item,"modelId",100));
    }
    static List<Fragment> refs(JsonNode values,Map<String,Fragment> from,int max) {
        if(!values.isArray()||values.size()>max)throw bad();
        var out=new ArrayList<Fragment>(); var seen=new HashSet<String>();
        for(var item:values){if(!item.isTextual()||!seen.add(item.asText())||!from.containsKey(item.asText()))throw bad(); out.add(from.get(item.asText()));}
        return List.copyOf(out);
    }
    static ResponseStatusException bad(){return new ResponseStatusException(BAD_GATEWAY,"模型输出格式或证据引用不合规，未保存结果。");}
}
