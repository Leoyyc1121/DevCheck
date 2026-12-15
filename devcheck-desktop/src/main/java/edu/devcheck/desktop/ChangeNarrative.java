package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.local.DiffFacts;
import edu.devcheck.contracts.BoundaryChange;
import java.util.*;

import static edu.devcheck.desktop.Api.items;

/** Describe each recorded fact independently of the optional criterion review and model advice. */
final class ChangeNarrative {
    private ChangeNarrative() {}

    static String describe(JsonNode report,JsonNode fact) {
        return describe(report,fact,false);
    }

    private static String describe(JsonNode report,JsonNode fact,boolean forReview) {
        String path=fact.path("path").asText();
        String action=switch(fact.path("type").asText()) {
            case "RENAMED" -> "将 "+fact.path("oldPath").asText()+" 重命名为 "+path;
            case "MODIFIED" -> "修改了 "+path;
            case "ADDED" -> "新增了 "+path;
            case "DELETED" -> "删除了 "+path;
            case "NO_NET_CHANGE" -> path+" 的改动相互抵消，与基准一致";
            case "SKIPPED" -> path+" 未比较内容，"+switch(fact.path("skipReason").asText()) {
                case "BINARY" -> "这是二进制文件";
                case "OVERSIZE" -> "文件超过分析大小限制";
                case "EXCLUDED" -> "该路径不在分析范围内";
                case "SYMLINK" -> "该路径是符号链接";
                case "UNREADABLE" -> "无法读取该文件";
                default -> "缺少跳过原因";
            };
            default -> path+" 的变更类型未知";
        };
        String layers=String.join("、",items(fact.path("layers")).stream().map(n->switch(n.asText()) {
            case "STAGED" -> "已暂存";
            case "UNSTAGED" -> "未暂存";
            case "UNTRACKED" -> "未跟踪";
            case "COMMITTED" -> "已提交";
            default -> n.asText();
        }).toList());
        String summary=action+(layers.isEmpty()?"":"（"+layers+"）")+"。";
        if(!ChangeReport.active(fact)) return summary;
        var boundary=boundary(report,fact);
        if(boundary.isPresent()) {
            var change=boundary.get();
            return summary+"基准「"+change.baseline()+"」，工作区「"+change.worktree()+"」。"
                    +(change.includesEquality()?"两侧相等时，条件由不成立变为成立。":"两侧相等时，条件由成立变为不成立。")
                    +(forReview?recheck(change):"");
        }
        List<String> before=List.of(),after=List.of();
        for (var ref:fact.path("sourceRefs")) {
            var source=DiffFacts.resolveSourceLocation(report,ref.asText());
            if(!source.isLocated() || source.side()==null)continue;
            var lines=source.text().lines().map(String::strip).filter(s->!s.isEmpty()).toList();
            if(source.side()==DiffFacts.SourceSide.BASELINE) before=lines;
            else after=lines;
        }
        if(before.equals(after))return summary+"现有片段未显示正文差异。";
        if(before.isEmpty() || after.isEmpty()){
            var available=before.isEmpty()?after:before;
            var declaration=available.stream().filter(s->s.matches(".*\\b(class|record|interface|enum)\\s+.*")).findFirst();
            return summary+(before.isEmpty()?"工作区":"基准")+"片段包含 "+quote(declaration.orElse(available.getFirst()))+"。";
        }
        if(before.getLast().startsWith("... [TRUNCATED:")||after.getLast().startsWith("... [TRUNCATED:"))
            return summary+"仅保留了局部片段，请对照两侧来源核实完整变化。";
        var removed=minus(before,after);
        var added=minus(after,before);
        if(removed.isEmpty()&&added.isEmpty())return summary+"片段的行顺序有变化。";
        List<String> sentences=new ArrayList<>();
        var updates=values(added);
        for(var entry:values(removed).entrySet()){
            var update=updates.get(entry.getKey());
            if(update==null)continue;
            var base=entry.getValue();
            sentences.add("将 "+entry.getKey()+" 从 "+quote(base.value())+" 调整为 "+quote(update.value())+"。");
            removed.remove(base.line());
            added.remove(update.line());
        }
        if(removed.size()==1 && added.size()==1 && path.endsWith(".java")) {
            String rule=addedGuard(removed.getFirst(),added.getFirst(),forReview);
            if(rule!=null)return (forReview?path.substring(path.lastIndexOf('/')+1)+" 的判断已修改。":summary)
                    +String.join("",sentences)+rule;
        }
        for(String value:removed)sentences.add("移除"+kind(value)+quote(value)+"。");
        for(String value:added)sentences.add("加入"+kind(value)+quote(value)+"。");
        return summary+String.join("",sentences);
    }

    static Optional<BoundaryChange> boundary(JsonNode report, JsonNode fact) {
        if (fact.path("sourceRefs").size()!=2) return Optional.empty();
        var pair=new ArrayList<BoundaryChange.Source>();
        for (var ref:fact.path("sourceRefs")) {
            var s=DiffFacts.resolveSourceLocation(report,ref.asText());
            if (!s.isLocated() || s.side()==null) return Optional.empty();
            pair.add(new BoundaryChange.Source(s.sourceId(),s.path(),s.startLine(),s.text(),s.side().name()));
        }
        return BoundaryChange.detect(fact.path("type").asText(),fact.path("path").asText(),
                fact.path("oldPath").asText(null),pair);
    }

    private static String recheck(BoundaryChange change) {
        for (String operand:List.of(change.left(),change.right())) {
            if (operand.matches("-?[0-9]{1,12}")) {
                long n=Long.parseLong(operand);
                return "建议分别复测 "+(n-1)+"、"+n+" 和 "+(n+1)+"，核对边界值。";
            }
        }
        return "建议复测两侧相等、略小和略大的情况。";
    }

    // Only translate a simple extra disjunct. No assumption about what the branch does.
    private static final java.util.regex.Pattern GUARD=java.util.regex.Pattern.compile(
            "if\\s*\\(([^()?:;]+)\\)\\s*\\{");
    private static final java.util.regex.Pattern COMPARISON=java.util.regex.Pattern.compile(
            "([\\w$]+)\\s*(>=|<=|==|!=|>|<)\\s*(-?\\d{1,12}|[a-zA-Z_$][\\w$]*)");
    static String addedGuard(String before,String after,boolean forReview) {
        var old=GUARD.matcher(before);
        var now=GUARD.matcher(after);
        if(!old.matches() || !now.matches())return null;
        String left=old.group(1).strip(), right=now.group(1).strip();
        if(!right.startsWith(left))return null;
        String extra=right.substring(left.length()).strip();
        if(!extra.startsWith("||"))return null;
        var term=COMPARISON.matcher(extra.substring(2).strip());
        if(!term.matches())return null;
        String field=term.group(1), limit=term.group(3);
        String operator=switch(term.group(2)) {
            case ">=" -> "大于等于";
            case "<=" -> "小于等于";
            case "==" -> "等于";
            case "!=" -> "不等于";
            case ">" -> "大于";
            default -> "小于";
        };
        if(forReview && limit.matches("-?(0|[1-9]\\d*)")) {
            long n=Long.parseLong(limit);
            return "建议将 "+field+" 分别设为 "+(n-1)+"、"+n+" 和 "+(n+1)+"，核对边界两侧是否符合需求。";
        }
        return "新增了一个判断。"+field+" "+operator+" "+limit+" 时也会进入这个分支。";
    }

    private static List<String> minus(List<String> left,List<String> right) {
        Map<String,Integer> counts=new HashMap<>();
        for(String line:right)counts.merge(line,1,Integer::sum);
        var result=new ArrayList<String>();
        for(String line:left)if(counts.merge(line,-1,Integer::sum)<0)result.add(line);
        return result;
    }

    private static String kind(String value) {
        if(value.matches("if\\s*\\(.*"))return "判断条件 ";
        if(value.startsWith("import "))return "导入 ";
        if(value.startsWith("return "))return "返回语句 ";
        if(value.startsWith("throw "))return "异常处理 ";
        return "内容 ";
    }

    private record Assignment(String line,String value) {}
    private static final java.util.regex.Pattern ASSIGNMENT=java.util.regex.Pattern.compile(
            "(?:[\\w$]+\\s+)*([\\w.$-]+)\\s*=\\s*([^=;]+);?");
    private static Map<String,Assignment> values(List<String> lines) {
        Map<String,Assignment> result=new LinkedHashMap<>();
        Set<String> duplicate=new HashSet<>();
        for(String line:lines){
            if(line.length()>512) continue;
            var m=ASSIGNMENT.matcher(line);
            if(m.matches() && result.put(m.group(1),new Assignment(line,m.group(2)))!=null)
                duplicate.add(m.group(1));
        }
        duplicate.forEach(result::remove);
        return result;
    }

    private static String quote(String value) {
        return "「"+(value.length()>130?value.substring(0,130)+"…":value)+"」";
    }

    static String review(JsonNode report, JsonNode ref, Api.State state) {
        String id=ref.path("acId").asText();
        var ac=state==null?Api.JSON.nullNode():state.ac(id);
        if(ac.isNull() || ac.path("revision").asInt(-1)!=ref.path("revision").asInt())
            return id+" · 无法核对原需求版本，不能使用当前需求推断影响。";
        String heading=id+" · "+ac.path("text").asText()+"\n";
        Set<String> paths=new HashSet<>();
        ac.path("selectedPaths").forEach(p->paths.add(p.asText()));
        if(paths.isEmpty())return heading+"未关联源码，无法确定改动与需求的关系。";
        Map<String,String> touched=new LinkedHashMap<>();
        List<String> findings=new ArrayList<>();
        for(var fact:report.path("changes")) {
            String path=fact.path("path").asText();
            boolean related=paths.contains(path)||paths.contains(fact.path("oldPath").asText(""));
            if(ChangeReport.active(fact)) {
                touched.put(fact.path("changeId").asText(),path);
                if(related)findings.add("直接涉及需求源码。"+describe(report,fact,true));
            } else if(related)findings.add(describe(report,fact));
        }
        for(var impact:report.path("impacts")) {
            String path=impact.path("path").asText();
            if(!paths.contains(path))continue;
            for(var key:impact.path("changeIds")) {
                String from=touched.get(key.asText());
                if(from!=null)findings.add("需求源码 "+path+" 直接依赖变更文件 "+from+"，可能受影响。");
            }
        }
        if(findings.isEmpty())return heading+"未发现关联文件或其一跳依赖发生变化，仍需运行测试确认。";
        return heading+String.join("\n",findings)+"\n请按这条需求复测，仅凭改动无法判定验收通过。";
    }
}
