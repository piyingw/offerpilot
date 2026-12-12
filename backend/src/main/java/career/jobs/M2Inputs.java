package career.jobs;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.springframework.web.server.ResponseStatusException;
import static org.springframework.http.HttpStatus.*;

record M2Inputs(List<M2Inputs.Fragment> resumeFragments,List<M2Inputs.Fragment> jdFragments) {
    record Fragment(String id,String text,String source,String section,Integer lineStart,Integer lineEnd) {}
    record Model(String modelMode,String modelId) {}
    private static final Pattern EMAIL=Pattern.compile("(?i)[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9-]+(?:\\.[a-z0-9-]+)+");
    private static final Pattern PHONE=Pattern.compile("(?<![0-9])(?:\\+?86[ -]?)?1[3-9][0-9](?:[ -]?[0-9]){8}(?![0-9])");
    private static final Pattern ID=Pattern.compile("(?i)(?<![0-9])[0-9]{17}[0-9X](?![0-9])");
    private static final Pattern HEADING=Pattern.compile("^ {0,3}(#{1,6})(?:[ \t]+|$)(.*)$");
    private static final Pattern SETEXT=Pattern.compile("^ {0,3}(=+|-+)[ \t]*$");
    private static final Pattern LIST=Pattern.compile("^\\s*(?:[-+*]|[0-9]{1,9}[.)])[ \t]+");
    private static final Pattern FENCE=Pattern.compile("^ {0,3}(`{3,}|~{3,})(.*)$");
    static M2Inputs from(WorkbenchStore.Detail detail) {
        var resume=new ArrayList<Fragment>(); var jd=new ArrayList<Fragment>();
        var saved=detail.jobSnapshot(); var row=saved.job().row();
        appendResume(resume,detail.resume().text());
        append(jd,"J","responsibilities",row.responsibilities());
        append(jd,"J","requirements",row.requirements());
        append(jd,"J","user_responsibilities",saved.userResponsibilities());
        append(jd,"J","user_requirements",saved.userRequirements());
        if (resume.isEmpty() || jd.isEmpty() || resume.size()>200 || jd.size()>200) {
            throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"输入没有可分析文本或片段超过 200，请缩短后建立新的工作台。");
        }
        return new M2Inputs(List.copyOf(resume),List.copyOf(jd));
    }
    private static String mask(String input) {
        // Match the longer ID pattern before the phone pattern.
        return PHONE.matcher(ID.matcher(EMAIL.matcher(input).replaceAll("[邮箱已隐藏]")).replaceAll("[证件号已隐藏]"))
            .replaceAll("[手机号已隐藏]");
    }
    private static void append(List<Fragment> values,String prefix,String source,String input) {
        for (String fragment:mask(input).split("\\R|(?<=[。！？；])")) {
            String text=fragment.strip();
            if (WorkbenchStore.meaningful(text)) values.add(new Fragment(prefix+(values.size()+1),text,source,null,null,null));
        }
    }
    private static void appendResume(List<Fragment> values,String input) {
        // A display anchor maps to source lines, not to the sanitised HTML or a model-provided offset.
        String[] lines=input.split("\\R",-1);
        if(lines[0].startsWith("\uFEFF"))lines[0]=lines[0].substring(1);
        int firstNonblank=0;
        while(firstNonblank<lines.length&&lines[firstNonblank].isBlank())firstNonblank++;
        var outline=new TreeMap<Integer,String>();
        var block=new ArrayList<String>();
        int first=0;
        String openedFence=null;
        for(int i=0;i<lines.length;i++){
            String line=lines[i];
            var fence=FENCE.matcher(line);
            if(openedFence!=null){
                if(fence.matches()&&fence.group(1).charAt(0)==openedFence.charAt(0)&&fence.group(1).length()>=openedFence.length()&&fence.group(2).isBlank())openedFence=null;
                continue;
            }
            var h=HEADING.matcher(line);
            var underline=i+1<lines.length?SETEXT.matcher(lines[i+1]):null;
            boolean lineHeading=h.matches();
            boolean setext=!lineHeading&&underline!=null&&underline.matches()&&!line.isBlank()&&!LIST.matcher(line).find()&&!thematic(line);
            boolean list=LIST.matcher(line).find();
            if(fence.matches()||lineHeading||setext||line.isBlank()||thematic(line)||list||
               (!block.isEmpty()&&block.getLast().stripTrailing().matches(".*[。！？；]$"))){
                emitResume(values,block,outline,first,i);
                block.clear();
            }
            if(fence.matches()){openedFence=fence.group(1);continue;}
            if(lineHeading||setext){
                int depth=lineHeading?h.group(1).length():(underline.group(1).startsWith("=")?1:2);
                String title=lineHeading?h.group(2).replaceFirst("[ \t]+#+[ \t]*$", "").strip():line.strip();
                outline.tailMap(depth,true).clear();
                // The top document title often holds the candidate's name and is not needed as evidence context.
                if((depth>1||i!=firstNonblank)&&!title.isBlank())outline.put(depth,mask(title));
                if(setext)i++;
                continue;
            }
            if(line.isBlank()||thematic(line))continue;
            if(block.isEmpty())first=i+1;
            block.add(list?LIST.matcher(line).replaceFirst(""):line.strip());
        }
        emitResume(values,block,outline,first,lines.length);
    }
    private static boolean thematic(String line){
        String text=line.strip();
        if(text.isEmpty()||"-*_".indexOf(text.charAt(0))<0)return false;
        char mark=text.charAt(0);
        int count=0;
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c==mark)count++;
            else if(c!=' '&&c!='\t')return false;
        }
        return count>=3;
    }
    private static void emitResume(List<Fragment> values,List<String> block,TreeMap<Integer,String> outline,int start,int end){
        if(block.isEmpty())return;
        String section=outline.isEmpty()?null:String.join(" › ",outline.values());
        if(section!=null&&section.codePointCount(0,section.length())>240)section=section.substring(0,section.offsetByCodePoints(0,239))+"…";
        String masked=mask(String.join("\n",block));
        String[] pieces=block.size()==1?masked.split("(?<=[。！？；])"):new String[]{masked};
        for(String piece:pieces){
            String text=piece.strip();
            if(!WorkbenchStore.meaningful(text))continue;
            if(text.codePointCount(0,text.length())>16000)throw new ResponseStatusException(UNPROCESSABLE_ENTITY,"简历段落过长，请分段后重试。");
            values.add(new Fragment("R"+(values.size()+1),text,"resume",section,start,end));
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
