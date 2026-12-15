package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.local.*;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.io.IOException;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static edu.devcheck.desktop.Workbench.*;
import static edu.devcheck.desktop.Api.*;

/** All mutable state belongs to the FX thread. Workers only capture the original project. */
final class ChangePane {
    private record Session(Api api, State state, Workspace disk, boolean git) {}
    private record Comparison(JsonNode request,int excluded) {}
    private record Archive(JsonNode report,String freshness,State state) {}
    private static final List<String> SCENARIOS=List.of("gitSuccess","gitEmpty","gitDegraded","gitLegacy",
            "changeTimeout","changeQueued","changeLegacy");
    private final Workbench app;
    private final ComboBox<String> branch=combo("branch"), history=combo("changeHistory"), sample=combo("changeSample");
    private final MenuButton filter=new MenuButton("关联条件");
    private final Button compare=button("compare","本地比较",true,this::compare);
    private final Button submit=button("analyze","提交分析",false,this::submit);
    private final Button query=button("loadChanges","查询历史",false,this::history);
    private final Button cancel=button("cancelChange","取消等待",false,this::cancel);
    private final Button retry=button("retryChange","重试",false,()->retry());
    private final Label status=label("","note");
    private final VBox body=new VBox(10), result=new VBox();
    private Session session;
    private Comparison preview;
    private JsonNode archived;
    private int rejected;
    private List<JsonNode> records=List.of();
    private AtomicBoolean ticket;
    private Thread worker;
    private Runnable again;
    private boolean initialized;

    ChangePane(Workbench app) { this.app=app; }

    Node view() {
        branch.setEditable(true);
        branch.setPromptText("选择分支或输入完整 SHA");
        branch.getEditor().textProperty().addListener((o,a,b)->invalidate());
        filter.setId("changeCriteria");
        history.setPromptText("选择历史报告");
        history.getSelectionModel().selectedIndexProperty().addListener((o,old,selected)->{
            int index=selected.intValue();
            if (ticket==null && index>=0 && index<records.size()) open(records.get(index));
        });
        sample.getItems().addAll("成功","空差异","模型降级","旧版缺来源","超时","排队中","旧版缺侧别");
        sample.getSelectionModel().selectFirst();
        sample.setOnAction(e->clearHistory());
        sample.setPrefWidth(140);
        status.setId("changeStatus");
        var tools=new VBox(8,row(branch,filter,compare,submit),row(sample,collapsed("更多选项",row(history,query))),row(status,spacer(),cancel,retry));
        tools.getStyleClass().add("changeTools");
        body.getChildren().addAll(tools,result);
        return body;
    }

    void clear() {
        if (ticket!=null) ticket.set(true);
        if (worker!=null && preview!=null) worker.interrupt();
        worker=null;
        ticket=null;
        session=null;
        initialized=false;
        again=null;
        preview=null;
        clearHistory();
        branch.getItems().clear();
        branch.setValue(null);
        branch.getEditor().clear();
        filter.getItems().clear();
        sample.getSelectionModel().selectFirst();
        result.getChildren().clear();
        status.setText("");
        controls();
    }

    void bind(Api api,State state,Workspace disk,boolean git) {
        String retained=branch.getEditor().getText();
        var checked=selection();
        clear();
        session=new Session(api,state,disk,git);
        sample.setManaged(api.fixture);
        sample.setVisible(api.fixture);
        submit.setText(api.fixture?"重放样例":"获取 AI 建议");
        branch.getEditor().setText(retained);
        for (var c:state.info().path("criteria")) {
            var ref=new DiffFacts.CriterionRef(c.path("acId").asText(),c.path("revision").asInt());
            var option=new CheckMenuItem(ref.acId()+" · "+c.path("text").asText().replaceAll("\\s+"," ").replaceFirst("^(.{40}).+$","$1…"));
            option.setUserData(ref);
            option.setSelected(checked.contains(ref));
            option.setOnAction(e->reviewSelection());
            filter.getItems().add(option);
        }
        updateFilter();
        controls();
    }

    private List<DiffFacts.CriterionRef> selection() {
        return filter.getItems().stream().filter(i->((CheckMenuItem)i).isSelected())
                .map(i->(DiffFacts.CriterionRef)i.getUserData()).toList();
    }

    private void updateFilter() { filter.setText(selection().isEmpty()?"审查需求（可选）":"审查需求 · "+selection().size()); }

    /** A different review scope never narrows or uploads the recorded local comparison. */
    private void reviewSelection() {
        updateFilter();
        if(preview==null){
            if(archived!=null)indicate("报告保留原有需求范围，请点本地比较查看新选择。",false);
            return;
        }
        var payload=(com.fasterxml.jackson.databind.node.ObjectNode)preview.request().deepCopy();
        var refs=payload.putArray("criteria");
        selection().stream().sorted(Comparator.comparing(DiffFacts.CriterionRef::acId))
                .forEach(c->refs.addObject().put("acId",c.acId()).put("revision",c.revision()));
        payload.put("idempotencyKey","chgjob-"+UUID.randomUUID());
        preview=new Comparison(payload,preview.excluded());
        again=null;
        result.getChildren().setAll(new ChangeColumns(payload,"本地 Git","未上传",session.state()));
        indicate("已按所选需求复核本次比较 · 本地排除 "+preview.excluded()+" 项敏感内容",false);
        controls();
    }

    private void invalidate() {
        if (preview==null) return;
        again=null;
        preview=null;
        result.getChildren().clear();
        indicate("基准或条件已更改，请重新比较",false);
        controls();
    }

    void onShown() {
        if (session==null || ticket!=null) return;
        // Another page may have written a test or changed the project since the last view.
        if (archived!=null) { open(archived); return; }
        if (initialized) return;
        var current=session;
        if (!current.git()) {
            indicate("当前目录不是 Git 仓库根目录，仍可查阅历史",true);
            return;
        }
        run("读取本地分支…",this::onShown,()->new GitBoundary(current.disk()).localBranches(),names->{
            initialized=true;
            String saved=branch.getEditor().getText();
            branch.getItems().setAll(names);
            if (!saved.isBlank()) { branch.setValue(saved); branch.getEditor().setText(saved); }
            else if (!names.isEmpty()) branch.setValue(names.contains("main")?"main":names.getFirst());
            indicate(names.isEmpty()?"暂无本地分支，可输入完整 SHA":"本地比较会列出全部改动，所选需求单独审查",false);
        });
    }

    private void compare() {
        var current=session;
        String baseline=branch.getEditor().getText().strip();
        var refs=selection();
        clearHistory();
        preview=null;
        result.getChildren().clear();
        run("正在读取基准、索引和工作区…",this::compare,()->{
            var set=new GitAnalyzer().compareToWorktree(current.disk(),baseline);
            return new Comparison(ChangeReport.request(set,refs),set.totalLocalSensitiveExcluded());
        },data->{
            preview=data;
            result.getChildren().setAll(new ChangeColumns(data.request(),"本地 Git","未上传",current.state()));
            indicate("比较完成 · 本地排除 "+data.excluded()+" 项敏感内容，未上传",false);
        });
    }

    private String scenario() {
        return session.api().fixture?SCENARIOS.get(sample.getSelectionModel().getSelectedIndex()):"";
    }

    private void submit() {
        var current=session;
        var api=current.api();
        String sampleName=scenario();
        if (!api.fixture && preview==null) { indicate("请重新比较后提交",true); return; }
        JsonNode request=api.fixture?JSON.createObjectNode():preview.request();
        Consent consent=null;
        if (!api.fixture) {
            StringBuilder details=new StringBuilder(api.address()+" · "+current.state().project()+"\n");
            for (var c:request.path("criteria")) details.append(c.path("acId").asText()).append(" · ")
                    .append(current.state().ac(c.path("acId").asText()).path("text").asText()).append('\n');
            if (!app.confirm("将下列 Git 事实和片段提交给所选后端？",details+request.toPrettyString())) {
                indicate("已取消，未提交",false); return;
            }
            if (items(request.path("changes")).stream().anyMatch(ChangeReport::active)) {
                try { consent=app.authorize("生成验证建议","仅使用预览中的改动、影响、相关片段和所选条件。建议不会自动执行。"); }
                catch (IOException e) { indicate(errorText(e),true); return; }
            }
        }
        Consent approved=consent;
        clearHistory();
        var cancelled=new AtomicBoolean();
        var selected=selection();
        run(cancelled,api.fixture?"重放固定作业，不上传本地差异…":"复核版本并等待分析…",this::submit,()->{
            if (!api.fixture) {
                var fresh=api.load(current.state().project());
                var now=new GitAnalyzer().compareToWorktree(current.disk(),request.path("baselineCommitSha").asText());
                if (!ChangeReport.criteriaCurrent(request,fresh)
                        || !request.equals(ChangeReport.request(now,selected,request.path("idempotencyKey").asText())))
                    throw new IOException("过期 · 工作区或条件已变更，请重新比较");
            }
            var report=api.analyzeChanges(current.state().base(),request,approved,sampleName,
                    cancelled::get);
            return inspect(current,report);
        },this::display);
    }

    private void clearHistory() {
        archived=null;
        rejected=0;
        records=List.of();
        history.setValue(null);
        history.getItems().clear();
        if (preview==null) result.getChildren().clear();
    }

    private void history() {
        var current=session;
        String name=switch (scenario()) {
            case "changeLegacy" -> "legacy";
            case "changeQueued","changeTimeout" -> "gitSuccess";
            default -> scenario();
        };
        preview=null;
        clearHistory();
        run("正在读取变更历史…",this::history,()->current.api().changeHistory(current.state().base(),name),list->{
            records=list.reports();
            rejected=list.rejected();
            history.getItems().setAll(records.stream().map(r->r.path("reportId").asText()+"  ·  "
                    +r.path("baselineCommitSha").asText().substring(0,10)).toList());
            if (records.isEmpty()) {
                if (rejected>0) indicate("无法核对 "+rejected+" 份报告的版本或引用，未显示这些报告",true);
                else indicate("暂无变更报告，请先完成一次分析",false);
            } else history.getSelectionModel().selectFirst();
        });
    }

    private void open(JsonNode report) {
        var current=session;
        archived=report;
        result.getChildren().clear();
        run("核对历史快照与当前版本…",()->open(report),()->inspect(current,report),this::display);
    }

    private static Archive inspect(Session current,JsonNode report) throws Exception {
        try {
            var latest=current.api().load(current.state().project());
            return new Archive(report,ChangeReport.freshness(report,latest,current.disk()),latest);
        } catch (IOException offline) {
            return new Archive(report,"无法核对当前版本 · 仅供追溯",null);
        }
    }

    private void display(Archive archive) {
        preview=null;
        JsonNode report=archive.report();
        archived=report;
        String tag=session.api().fixture?"固定样例":"归档报告";
        result.getChildren().setAll(new ChangeColumns(report,tag,archive.freshness(),archive.state()));
        String detail=ChangeReport.directionRejected(report)?"建议未通过方向核对，保留 Git 事实":switch (report.path("suggestionStatus").asText()) {
            case "UNAVAILABLE" -> "已降级 · 保留 Git 事实，重新比较后可再次授权";
            case "NOT_REQUESTED" -> ChangeReport.validSuggestions(report)
                    ? ChangeReport.notRequestedSummary(report) : "建议状态与内容矛盾，未展示建议";
            case "AVAILABLE" -> ChangeReport.validSuggestions(report)?"验证建议仅供参考":"建议缺少有效依据";
            default -> "旧版 · 缺失的来源无法定位";
        };
        String skipped=rejected==0?"":" · 已跳过 "+rejected+" 份版本或引用无效的报告";
        indicate(report.path("reportId").asText()+" · "+detail+skipped,rejected>0);
    }

    private void indicate(String text,boolean error) {
        status.setText(text);
        status.setStyle(error?"-fx-text-fill:#ac3828;":"");
        app.changeNotice(text,error);
    }

    private void controls() {
        boolean working=ticket!=null;
        branch.setDisable(working || session==null || !session.git());
        compare.setDisable(branch.isDisable());
        filter.setDisable(working || filter.getItems().isEmpty());
        sample.setDisable(working);
        submit.setDisable(working || session==null || (!session.api().fixture && preview==null));
        query.setDisable(working);
        history.setDisable(working || records.isEmpty());
        cancel.setVisible(working);
        cancel.setManaged(working);
        retry.setVisible(!working && again!=null);
        retry.setManaged(retry.isVisible());
    }

    private void retry() { if (again!=null) again.run(); }

    private void cancel() {
        if (worker!=null) worker.interrupt();
        if (ticket!=null) ticket.set(true);
        ticket=null;
        controls();
        indicate("已取消本地等待，已提交的作业可查询历史",false);
    }

    private <T> void run(String caption,Runnable retryAction,Callable<T> work,Consumer<T> complete) {
        run(new AtomicBoolean(),caption,retryAction,work,complete);
    }

    private <T> void run(AtomicBoolean token,String caption,Runnable retryAction,Callable<T> work,Consumer<T> complete) {
        if (ticket!=null || session==null) return;
        ticket=token;
        again=retryAction;
        controls();
        indicate(caption,false);
        worker=Thread.startVirtualThread(()->{
            try {
                T value=work.call();
                Platform.runLater(()->{
                    if (ticket!=token || token.get()) return;
                    ticket=null;
                    worker=null;
                    again=null;
                    try { complete.accept(value); }
                    catch (RuntimeException e) { indicate("无法展示该报告，请核对返回格式",true); }
                    finally { controls(); }
                });
            } catch (Exception e) {
                Platform.runLater(()->{
                    if (ticket!=token || token.get()) return;
                    ticket=null;
                    worker=null;
                    indicate(errorText(e),true);
                    controls();
                });
            }
        });
    }
}
