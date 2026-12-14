package edu.devcheck.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import edu.devcheck.local.*;
import edu.devcheck.contracts.BackendTarget;
import javafx.application.*;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import java.io.IOException;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import static edu.devcheck.desktop.Api.*;

public final class Workbench extends Application {
    private final String[] names = {"连接项目","需求与快照","审核草稿","测试映射","本地运行","验收报告","模型设置","变更分析"};
    private final String[] cues = {"连接本机服务，选择一个受信任的 Maven 项目。","录入可验证的条件，只上传你确认过的内容。",
            "逐行检查测试代码、写入目标和来源。","指定每条条件必须通过的测试方法。","在本机执行固定的 Maven test 命令。","对照当次证据与当前文件，查看逐条结论。","使用自己的账号测试模型服务，无需先连接项目。","按基准比较当前工作区。影响只追踪一跳静态依赖，无法覆盖反射和动态配置。"};
    private final List<Button> nav = new ArrayList<>();
    private final List<Node> pages = new ArrayList<>();
    private final BorderPane root = new BorderPane();
    private final VBox content = new VBox(14);
    private final Label title = label("","title"), hint = label("","sub"), notice = label("请选择本地项目","note");
    private final Label mode = label("未连接","badge"), project = label("尚未载入项目","sideInfo");
    private final Label version = label("","sub"), folder = label("","sub");
    private final TextField directory = input("directory","包含 pom.xml 的项目目录");
    private final TextField projectName = input("name","新项目名称");
    private final Button connectButton = button("connect","连接并列出项目",false,this::connect);
    private final ComboBox<String> service = combo("service"), existing = combo("existing");
    private final ComboBox<String> conditions = combo("conditions"), drafts = combo("drafts"), mappingAc = combo("mappingAc");
    private final TextField ac = input("ac","AC-PRICE-01"), reviewer = input("reviewer","确认人，例如 part1");
    private final TextArea description = area("description",3,true), code = area("code",13,false);
    private final TextArea keys = area("keys",4,true), output = area("output",12,false);
    private final ListView<String> sources = new ListView<>();
    private final ComboBox<String> scenario = combo("scenario");
    private final Label draftInfo = label("请求草稿，或从项目中恢复。","sub"), mapInfo = label("","sub");
    private final Label runInfo = label("尚未运行","sub");
    private final VBox results = new VBox(10);
    private final AtomicBoolean stopRequested = new AtomicBoolean();
    private final Button cancel = button("cancel","取消等待",false,()->{ stopRequested.set(true); message("取消中…",false); });
    private final ProgressIndicator progress = new ProgressIndicator();
    private final Map<UUID,AtomicBoolean> pending = new LinkedHashMap<>();
    private final Label jobStatus = label("","sub");
    private final ComboBox<String> draftScenario = combo("draftScenario");
    private final Button stopJobs = button("stopJobs","取消草稿等待",false,this::stopDrafts);
    private Stage stage;
    private Workspace ws;
    private Api client;
    private State state;
    private List<JsonNode> projects = List.of(), savedDrafts = List.of();
    private JsonNode draft;
    private MavenRunner.Result last;
    private int page;
    private boolean busy;

    private final ChangePane changes = new ChangePane(this);
    private final String configured = System.getenv(BackendTarget.ENV);
    private final TextField address = input("backendUrl","默认 " + BackendTarget.DEFAULT + "  ·  手填地址仅连接已有服务");
    private final ScrollPane scroll = new ScrollPane(content);
    private boolean sourceStale;
    private final MavenRunner runner;
    public Workbench() { this(new MavenRunner()); }
    Workbench(MavenRunner runner) { this.runner = runner; }

    static Label label(String text,String css) {
        Label label = new Label(text);
        label.getStyleClass().add(css);
        label.setWrapText(true);
        label.setMinWidth(0);
        return label;
    }
    static TextField input(String id,String prompt) {
        var field = new TextField();
        field.setId(id);
        field.setPromptText(prompt);
        field.setMinWidth(0);
        HBox.setHgrow(field,Priority.ALWAYS);
        return field;
    }
    static TextArea area(String id,int rows,boolean edit) {
        var field = new TextArea();
        field.setId(id);
        field.setEditable(edit);
        field.setPrefRowCount(rows);
        field.setWrapText(edit);
        if (!edit) field.getStyleClass().add("code");
        return field;
    }
    static ComboBox<String> combo(String id) {
        ComboBox<String> box = new ComboBox<>();
        box.setId(id);
        box.setMaxWidth(Double.MAX_VALUE);
        box.setPrefWidth(300);
        box.setMinWidth(0);
        HBox.setHgrow(box,Priority.ALWAYS);
        return box;
    }
    static Button button(String id,String text,boolean primary,Runnable action) {
        var b = new Button(text);
        b.setId(id);
        b.setMinWidth(Region.USE_PREF_SIZE);
        b.getStyleClass().add(primary?"primary":"secondary");
        b.setOnAction(e->action.run());
        return b;
    }
    static HBox row(Node... children) {
        var row = new HBox(10,children);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }
    static VBox card(String header,Node... children) {
        var box = new VBox(12,label(header,"heading"));
        box.getChildren().addAll(children);
        box.getStyleClass().add("card");
        return box;
    }
    static Region spacer() {
        Region r = new Region();
        HBox.setHgrow(r,Priority.ALWAYS);
        VBox.setVgrow(r,Priority.ALWAYS);
        return r;
    }
    @Override public void start(Stage stage) {
        this.stage = stage;
        var logo = row(label("✓","symbol"),label("DevCheck","brand"));
        var side = new VBox(4,logo,label("交付验收工作台","tagline"));
        side.getStyleClass().add("sidebar");
        side.setPrefWidth(198);
        side.setMinWidth(198);
        project.setMaxHeight(54);
        side.getChildren().add(label("WORKFLOW","eyebrow"));
        for (int i:new int[]{0,1,2,3,4,5,7,6}) {
            int index=i;
            Button link = button("nav"+i,i==6?"⚙     模型设置":"0"+(i==7?7:i+1)+"     "+names[i],false,()->show(index));
            link.setMaxWidth(Double.MAX_VALUE);
            link.getStyleClass().setAll("button","nav");
            nav.add(link);
            side.getChildren().add(link);
        }
        side.getChildren().addAll(spacer(),label("CURRENT PROJECT","eyebrow"),project,label("Java 21  /  Maven  /  JUnit 5","tagline"));
        root.setLeft(side);
        buildPages();
        content.setMinWidth(0);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        var header = new VBox(5,row(title,spacer(),mode),hint);
        header.setPadding(new Insets(18,24,8,24));
        var main = new BorderPane(scroll,header,null,null,null);
        progress.setMaxSize(18,18);
        notice.setId("notice");
        mode.setId("mode");
        runInfo.setId("runInfo");
        draftInfo.setId("draftInfo");
        mapInfo.setId("mapInfo");
        var footer = row(progress,notice,spacer(),cancel,button("refresh","刷新项目",false,this::refresh));
        footer.getStyleClass().add("footer");
        main.setBottom(footer);
        content.setPadding(new Insets(8,24,24,24));
        root.setCenter(main);
        var scene = new Scene(root,1110,780);
        scene.getStylesheets().add(Objects.requireNonNull(getClass().getResource("/workbench.css")).toExternalForm());
        stage.setTitle("DevCheck  ·  交付验收");
        stage.setMinWidth(980);
        stage.setMinHeight(650);
        stage.setScene(scene);
        stage.setOnCloseRequest(e -> {
            changes.clear();
            stopDrafts();
            if (busy) { e.consume(); stopRequested.set(true); message("正在取消任务，请稍后关闭",false); }
        });
        setBusy(false,false);
        show(0);
        stage.show();
        if (autoConnect()) {
            System.out.println("DevCheck desktop ready");
            Platform.runLater(this::connect);
        }
    }

    private static boolean autoConnect() {
        return "true".equals(System.getenv("DEV_CHECK_AUTO_CONNECT"))
                || !Objects.toString(System.getenv(BackendTarget.ENV),"").isBlank();
    }

    private void buildPages() {
        service.getItems().addAll("REAL  ·  本机或容器后端","固定样例  ·  127.0.0.1:18080");
        service.getSelectionModel().selectFirst();
        if (configured!=null) {
            try { address.setText(BackendTarget.resolve(null,configured).origin().toString()); }
            catch (IllegalArgumentException invalid) { address.setPromptText(invalid.getMessage()); }
        }
        service.setOnAction(e -> {
            address.setDisable(service.getSelectionModel().getSelectedIndex()==1);
            changeTarget();
        });
        address.textProperty().addListener((o,a,b)->changeTarget());
        directory.textProperty().addListener((o,a,b)->{
            if (state!=null && !busy) {
                clearProject();
                message("工作目录已更改，请重新打开项目",false);
            }
        });
        existing.setPromptText("连接后选择已保存的项目");
        pages.add(new VBox(16,
                card("01    选择工作目录",row(directory,button("browse","浏览目录",false,()->{
                    var pick = new DirectoryChooser();
                    pick.setTitle("选择单模块 Maven 项目");
                    var file = pick.showDialog(stage);
                    if (file != null) { directory.setText(file.toString()); projectName.setText(file.getName()); }
                })),label("仅支持单模块 Maven 工程。导入不会执行构建，也不会自动上传文件。","sub")),
                card("02    连接服务",row(service,connectButton),
                        address,label("仅支持本机 HTTP 环回地址。外部后端使用服务端模型配置。","sub"),
            row(existing,button("restore","恢复项目",false,()->open(true))),
                        new Separator(),row(projectName,button("create","创建并进入  →",true,()->open(false)))),
                card("首次体验",label("选择自己的单模块 Maven 项目，填写名称后点击「创建并进入」。已有项目可从列表恢复。固定样例仅用于演示，需要另行启动样例服务。","sub"),folder)));
        conditions.setPromptText("选择已有条件");
        conditions.setOnAction(e->selectCondition());
        sources.setId("sources");
        sources.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        sources.setPrefHeight(148);
        sources.setPlaceholder(label("暂无可选文件","sub"));
        pages.add(new VBox(14,card("验收条件",row(conditions,button("newAc","新增条件",false,this::clearAc)),
                        row(ac,button("save","保存条件",true,this::save)),description,version),
                card("关联源码",label("按 Ctrl / ⌘ 多选，最多 8 个文件，共 32 KiB。上传前会显示完整清单与正文。","sub"),
                        sources,row(button("snapshot","预览并上传快照",true,this::snapshot),button("nextDraft","审核草稿  →",false,()->show(2))))));
        drafts.setPromptText("选择历史草稿");
        drafts.getSelectionModel().selectedIndexProperty().addListener((observable,previous,index)->{
            int i=index.intValue();
            if (i>=0 && i<savedDrafts.size()) displayDraft(savedDrafts.get(i));
        });
        draftScenario.getItems().addAll("样例 · 正常","样例 · 排队","样例 · 超时");
        draftScenario.getSelectionModel().selectFirst();
        jobStatus.setId("jobStatus");
        pendingStatus();
        pages.add(card("测试草稿",row(drafts,button("generate","为当前条件生成",true,this::generate)),
                row(draftScenario,jobStatus,stopJobs),draftInfo,code,row(button("reject","拒绝草稿",false,this::reject),
                button("write","审核并写入",true,()->prepare(Review.Action.WRITE)),
                spacer(),button("nextMapping","测试映射  →",false,()->show(3)))));
        mappingAc.setOnAction(e->selectMapping());
        keys.setPromptText("demo.PriceTest#rejectsNegative");
        pages.add(card("确认必需测试",mappingAc,mapInfo,
                label("每行输入一个精确的「全限定类名#XML testcase.name」，参数化名称原样保留。留空表示缺少映射证据。","sub"),
                keys,reviewer,row(button("map","确认映射",true,this::saveMapping),
                button("history","映射历史",false,this::mappingHistory),spacer(),button("nextRun","本地运行  →",false,()->show(4)))));
        pages.add(card("Maven  ·  test",label("仅运行可信项目。项目自身的构建插件和测试可访问本机资源。超时 120 秒，运行与上传分别确认。","sub"),
                row(button("run","审核并运行",true,()->prepare(Review.Action.RUN)),
                    button("upload","预览并上传报告",false,this::upload),spacer(),button("nextReport","验收报告  →",false,()->show(5))),
                runInfo,output));
        scenario.getItems().addAll("通过 · 样例","失败 · 样例","缺少证据 · 样例");
        scenario.getSelectionModel().selectFirst();
        results.setId("results");
        pages.add(card("逐条验收结果",row(scenario,button("reports","查询最新与历史",true,this::reports)),
                label("通过仅表示对应的映射测试已通过。旧版本和缺失元数据的报告仅供追溯。","sub"),results));
        pages.add(modelPage());
        pages.add(changes.view());
    }

    private final ComboBox<String> access = combo("access");
    private final CheckBox explain = new CheckBox("上传运行报告时申请模型解释");
    private final PasswordField sessionKey = new PasswordField();
    private final TextField providerBase = input("modelBase","HTTPS Base URL");
    private final TextField providerModel = input("modelId","模型 ID");
    private volatile long consentRevision;

    Consent authorize(String purpose,String scope) throws IOException {
        int option=access.getSelectionModel().getSelectedIndex();
        if (option<1) throw new IOException("请在模型设置选择本次授权方式");
        long revision=consentRevision;
        String key=null;
        if (option==1) {
            if (client==null || client.external) throw new IOException("当前目标不接收客户端密钥，请选择服务端授权");
            if (!providerBase.getText().strip().equals("https://api.deepseek.com")
                    || !providerModel.getText().strip().equals("deepseek-flash") || sessionKey.getText().isBlank())
                throw new IOException("会话授权需要 https://api.deepseek.com、deepseek-flash 和本次会话密钥");
            key=sessionKey.getText().strip();
        }
        if (!confirm("授权本次"+purpose+"？可能消耗模型额度",
                "https://api.deepseek.com · deepseek-flash · "+access.getValue()+"\n"+scope))
            throw new IOException("已取消授权");
        return new Consent(key,()->revision==consentRevision);
    }

    @Override public void stop() {
        sessionKey.clear();
        consentRevision++;
    }

    private Node modelPage() {
        var base = providerBase;
        base.setText(ModelProbe.BASE);
        var model = providerModel;
        model.setText(ModelProbe.DEFAULT_MODEL);
        var key = sessionKey;
        access.getItems().addAll("未授权","本次使用客户端密钥","本次使用后端配置");
        access.getSelectionModel().selectFirst();
        access.valueProperty().addListener(o->consentRevision++);
        key.setId("modelKey");
        key.setPromptText("粘贴有效的 API Key，仅本次会话可用");
        var status = label("尚未测试","note");
        status.setId("modelStatus");
        var test = button("modelTest","测试连接",true,()->{});
        Runnable reset = () -> {
            consentRevision++;
            status.setText("尚未测试");
            test.setDisable(false);
        };
        base.textProperty().addListener((v,before,after)->{ key.clear(); reset.run(); });
        model.textProperty().addListener(o->reset.run());
        key.textProperty().addListener(o->reset.run());
        var catalog = button("modelCatalog","检查模型列表",false,()->{});
        Consumer<Boolean> check = listOnly -> {
            try {
                String selected=model.getText().strip();
                var req = listOnly ? ModelProbe.catalog(base.getText(),key.getText().strip())
                        : ModelProbe.request(base.getText(),selected,key.getText().strip());
                String description = listOnly
                        ? "仅用 API Key 查询模型列表，在本机比对模型 ID。不会请求生成文本。"
                        : "模型  "+selected+"\n仅发送 API Key 和「回复 OK」，最多生成 16 个 token。";
                if (!confirm("向 "+req.uri().getHost()+(listOnly?" 查询模型列表？":" 发送一次连接测试？"),
                        req.uri()+"\n"+description+"\n请确认这是你信任的服务地址。不会发送源码或测试报告。")) return;
                status.setText("正在连接…");
                task(listOnly?"正在读取模型列表…":"正在测试模型连接…",false,()->ModelProbe.run(req,selected),result->{
                    status.setText(result);
                    boolean success=ModelProbe.OK.equals(result);
                    if (success) test.setDisable(true);
                    message(result,!success && !(listOnly && result.startsWith("HTTP 200")));
                    if(req.uri().equals(java.net.URI.create(ModelProbe.BASE+"/chat/completions")))
                        System.out.println(success ? "DevCheck model check: Tongji HTTP 200, chat response received"
                                : "DevCheck model check: "+result);
                });
            } catch (IllegalArgumentException bad) {
                status.setText(bad.getMessage());
            } catch (IOException invalid) { status.setText("请检查模型设置"); }
        };
        catalog.setOnAction(event->check.accept(true));
        test.setOnAction(event->check.accept(false));
        return card("OpenAI 兼容服务",label("接口地址  ·  Base URL","sub"),base,
                label("模型 ID  ·  Chat Completions","sub"),model,
                label("API Key  ·  退出后清除","sub"),key,
                label("修改地址会清空密钥。只在你确认后发出测试请求，密钥不写入文件或项目。"
                        +"业务调用仅支持 deepseek-flash。连接测试与业务授权相互独立。","sub"),
                row(access,explain),
                row(catalog,test,button("clearModelKey","清除密钥",false,key::clear),spacer(),
                        button("backToProject","返回项目",false,()->show(0))),status);
    }

    private void show(int index) { show(index,true); }
    private void show(int index,boolean query) {
        if (index>0 && index!=6 && (state==null || client==null)) { message("请先创建或恢复项目",true); return; }
        scroll.setVvalue(0);
        page=index;
        title.setText(names[index]);
        hint.setText(cues[index]);
        for (int i=0;i<nav.size();i++) {
            nav.get(i).getStyleClass().remove("current");
            if (nav.get(i).getId().equals("nav"+index)) nav.get(i).getStyleClass().add("current");
        }
        content.getChildren().setAll(pages.get(index));
        if (index==7) {
            message("当前项目 · "+state.info().path("project").path("name").asText(),false);
            changes.onShown();
            return;
        }
        if (index==5 && query && !busy) reports();
        if(index==6) message("密钥仅在本次客户端会话中使用",false);
        else if (index!=5 && !busy && state!=null) message("当前项目 · "+state.info().path("project").path("name").asText(),false);
    }
    private void setBusy(boolean value,boolean cancellable) {
        busy=value;
        pages.forEach(node->node.setDisable(value));
        nav.forEach(node->node.setDisable(value));
        progress.setVisible(value);
        progress.setManaged(value);
        cancel.setVisible(value && cancellable);
        cancel.setManaged(value && cancellable);
    }
    void message(String text,boolean error) {
        notice.setText(text);
        notice.setStyle(error?"-fx-text-fill: #b63126;":"");
    }
    void changeNotice(String text, boolean error) {
        if (page==7 && !busy) {
            String projectName=state.info().path("project").path("name").asText();
            message(error?text:"当前项目 · "+projectName+"   /   变更分析",error);
        }
    }
    static String errorText(Exception error) {
        if (error instanceof java.net.ConnectException) return "服务不可用，请启动目标服务后重试连接";
        if (error instanceof java.net.http.HttpTimeoutException) return "HTTP 请求超时，请检查连接后重试";
        if (error instanceof InterruptedException) return "已取消等待";
        if (error instanceof GitAnalyzer.GitAnalysisException git) return git.getMessage();
        if (error.getClass()==IOException.class) {
            String detail=Objects.toString(error.getMessage(),"操作失败");
            return switch (detail) {
                case "MODEL_TIMEOUT" -> "MODEL_TIMEOUT · 模型超时，请检查历史后重试";
                case "CANCELLED" -> "已取消等待";
                default -> detail;
            };
        }
        return "操作失败 · " + error.getClass().getSimpleName()+"，请检查服务或输入后重试";
    }
    private void warn(Exception error) { message(errorText(error),true); }
    private <T> void task(String caption,Callable<T> work,Consumer<T> done) { task(caption,false,work,done); }
    private <T> void task(String caption,boolean cancellable,Callable<T> work,Consumer<T> done) {
        if (busy) return;
        stopRequested.set(false);
        setBusy(true,cancellable);
        message(caption,false);
        Thread.startVirtualThread(()->{
            try {
                T result=work.call();
                Platform.runLater(()->{
                    setBusy(false,false);
                    if (stopRequested.get() && !(result instanceof MavenRunner.Result)) { message("操作已取消",false); return; }
                    message("操作已返回",false);
                    try { done.accept(result); } catch (RuntimeException e) { warn(e); }
                });
            } catch (Exception e) {
                Platform.runLater(()->{ setBusy(false,false); warn(e); });
            }
        });
    }

    boolean confirm(String heading,String text) {
        var alert=new Alert(Alert.AlertType.CONFIRMATION,"",ButtonType.CANCEL,ButtonType.OK);
        alert.initOwner(stage);
        alert.setTitle("DevCheck · 请确认");
        alert.setResizable(true);
        alert.setHeaderText(heading);
        var preview=area("preview",Math.min(18,Math.max(5,text.lines().toList().size()+1)),false);
        preview.setPrefWidth(670);
        preview.setText(text);
        preview.setWrapText(true);
        alert.getDialogPane().setContent(preview);
        return alert.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;
    }

    private void changeTarget() {
        sessionKey.clear();
        access.getSelectionModel().selectFirst();
        explain.setSelected(false);
        disconnect();
        connectButton.setText("连接并列出项目");
        message("连接目标已变更，请重新连接",false);
    }
    private void clearProject() {
        stopDrafts();
        consentRevision++;
        changes.clear();
        state=null;
        ws=null;
        sourceStale=false;
        project.setText("尚未载入项目");
        folder.setText("");
        savedDrafts=List.of();
        for (var field:List.of(conditions,drafts,mappingAc)) {
            field.setValue(null);
            field.getItems().clear();
        }
        sources.getItems().clear();
        clearAc();
        reviewer.clear();
        keys.clear();
        mapInfo.setText("");
        scenario.getSelectionModel().selectFirst();
        draftScenario.getSelectionModel().selectFirst();
        resetOutput();
    }
    private void disconnect() {
        clearProject();
        client=null;
        existing.setValue(null);
        existing.getItems().clear();
        projects=List.of();
        mode.setText("未连接");
        mode.setStyle("");
    }
    private void resetOutput() {
        displayDraft(null);
        output.clear();
        runInfo.setText("尚未运行");
        results.getChildren().clear();
        last=null;
    }
    private void connect() {
        connectButton.setText("重试连接");
        boolean fixed=service.getSelectionModel().getSelectedIndex()==1;
        Api api;
        try {
            api=fixed?new Api(BackendTarget.FIXTURE_PORT,true):new Api(BackendTarget.resolve(address.getText(),configured));
        } catch (IllegalArgumentException invalid) { message(invalid.getMessage(),true); return; }
        mode.setText("未连接  ·  "+api.address());
        mode.setStyle("-fx-background-color:#fff0cc;-fx-text-fill:#87520b;");
        String previous=existing.getValue();
        client=null;
        stopDrafts();
        task("连接服务…",api::projects,data->{
            client=api;
            projects=items(data);
            existing.getItems().setAll(projects.stream().map(n->n.path("name").asText()+"   /   "+n.path("projectId").asText()).toList());
            connectButton.setText("重新连接");
            if (previous!=null && existing.getItems().contains(previous)) existing.setValue(previous);
            else existing.getSelectionModel().selectFirst();
            mode.setText((fixed?"FIXTURE  ·  固定样例  ·  ":"REAL  ·  ")+api.address());
            mode.setStyle(fixed?"-fx-background-color: #fff0cc; -fx-text-fill: #87520b;":"");
            message("已连接 · "+projects.size()+" 个项目",false);
            if (!fixed && autoConnect()) {
                System.out.println("DevCheck desktop connected: REAL /api/projects");
            }
        });
    }
    record Loaded(Workspace disk,State remote,Workspace.Snapshot local,boolean git) {}
    private Loaded load(Workspace disk,String id) throws Exception {
        return new Loaded(disk,client.load(id),disk.snapshot(Workspace.Scope.SOURCE),new GitBoundary(disk).isRepository());
    }
    private void open(boolean restore) {
        if (client==null) { message("请先连接服务",true); return; }
        int index=existing.getSelectionModel().getSelectedIndex();
        String dir=directory.getText().strip(), name=projectName.getText().strip();
        if (dir.isEmpty() || (restore? index<0 : name.isEmpty())) { message("请输入目录并选择项目或填写名称",true); return; }
        if (!restore || state==null || !state.project().equals(projects.get(index).path("projectId").asText()))
            clearProject();
        task("检查目录和项目版本…",()->{
            var disk=new Workspace(Path.of(dir));
            disk.snapshot(Workspace.Scope.SOURCE);
            String id=(restore?projects.get(index):client.post("/projects",Map.of("name",name))).path("projectId").asText();
            return load(disk,id);
        },loaded->{
            install(loaded,null);
            show(1);
            if (!state.sid().isBlank() && !state.hash().equals(loaded.local().hash())) message("源码已变更 · 请重新上传快照",true);
        });
    }
    private void install(Loaded loaded,String selected) {
        stopDrafts();
        ws=loaded.disk();
        state=loaded.remote();
        sourceStale=!state.sid().isBlank() && !state.hash().equals(loaded.local().hash());
        changes.bind(client,state,ws,loaded.git());
        if (page==7) changes.onShown();
        project.setText(state.info().path("project").path("name").asText()+"\n"+(loaded.git()?"Git  ·  已识别":"本地目录"));
        folder.setText(ws.root().toString());
        sources.getItems().setAll(loaded.local().files().keySet());
        var ids=items(state.info().path("criteria")).stream().map(n->n.path("acId").asText()).toList();
        conditions.getItems().setAll(ids);
        mappingAc.getItems().setAll(ids);
        if (ids.isEmpty()) {
            clearAc();
            keys.clear();
            mapInfo.setText("请先添加验收条件");
        }
        else {
            conditions.setValue(selected!=null && ids.contains(selected)?selected:ids.getFirst());
            selectCondition();
        }
        savedDrafts=items(state.drafts());
        drafts.getItems().setAll(savedDrafts.stream().map(d->(!sourceStale && state.current(d)?"":"过期 · ")+d.path("acId").asText()
                +" / r"+d.path("revision").asInt()+" / "+d.path("draftId").asText()).toList());
        drafts.getSelectionModel().clearSelection();
        displayDraft(null);
        results.getChildren().clear();
        draftScenario.setVisible(client.fixture);
        draftScenario.setManaged(client.fixture);
        scenario.setVisible(client.fixture);
        scenario.setManaged(client.fixture);
        message(sourceStale?"源码已变更 · 请重新上传快照":"已同步 · "+ids.size()+" 条条件，"+savedDrafts.size()+" 份草稿",sourceStale);
    }
    private void refresh() {
        if (state==null || client==null || busy) return;
        String selected=conditions.getValue();
        task("刷新中…",()->load(ws,state.project()),loaded->install(loaded,selected));
    }
    private void clearAc() {
        conditions.getSelectionModel().clearSelection();
        ac.setEditable(true);
        ac.clear();
        description.clear();
        sources.getSelectionModel().clearSelection();
        version.setText("新条件 · 请选择需要关联的文件");
    }
    private void selectCondition() {
        String id=conditions.getValue();
        if (id==null || state==null) return;
        JsonNode c=state.ac(id);
        ac.setText(id);
        ac.setEditable(false);
        description.setText(c.path("text").asText());
        version.setText("修订 r"+c.path("revision").asInt()+"   ·   快照 "+(state.sid().isBlank()?"尚未上传":state.sid()));
        sources.getSelectionModel().clearSelection();
        for (var path:c.path("selectedPaths")) sources.getSelectionModel().select(path.asText());
        mappingAc.setValue(id);
        selectMapping();
        displayDraft(null);
    }
    private void save() {
        String id=ac.getText().strip(), text=description.getText().strip();
        if (id.isBlank() || id.length()>128 || id.contains("/") || text.isBlank()) {
            message("请输入有效的条件编号和非空内容",true); return;
        }
        if (ac.isEditable() && !state.ac(id).isNull()) { message("编号已存在，请选择已有条件后编辑",true); return; }
        int rev=ac.isEditable()?0:state.ref(id).revision();
        List<String> paths=List.copyOf(sources.getSelectionModel().getSelectedItems());
        task("保存需求版本…",()->{
            if (!paths.isEmpty()) ws.select(paths);
            client.post(state.base()+"/criteria",Map.of("acId",id,"text",text,"expectedRevision",rev,"selectedPaths",paths));
            return load(ws,state.project());
        },loaded->{
            install(loaded,id);
            message(client.fixture?"固定样例只读 · 返回预设条件":"已保存新修订 · 旧修订和旧映射仅供追溯",false);
        });
    }
    private void snapshot() {
        var chosen=List.copyOf(sources.getSelectionModel().getSelectedItems());
        String selected=conditions.getValue();
        task("核对文件清单…",()->ws.select(chosen),preview->{
            var details=new StringBuilder("生产清单 · 仅路径和 SHA-256\n");
            preview.manifest().files().forEach((file,hash)->details.append(file).append("  ").append(hash).append("\n"));
            for (var part:preview.chunks()) details.append("\n上传正文 · ").append(part.path()).append('\n').append(part.text());
            if (!confirm("确认有权发送以下清单和选中正文？",details.toString())) { message("未上传",false); return; }
            task("上传快照…",()->{
                if (!ws.select(chosen).equals(preview)) throw new IOException("SNAPSHOT_CONFLICT · 文件已变更");
                client.snapshot(state,preview);
                return load(ws,state.project());
            },loaded->install(loaded,selected));
        });
    }
    private void generate() {
        String selected=conditions.getValue();
        if (selected==null) { message("请先保存并选择条件",true); return; }
        if (pending.size()>=2) { message("已有两项草稿任务，请等待或取消",true); return; }
        Api serviceAtStart=client;
        State before=state;
        Workspace disk=ws;
        var token=UUID.randomUUID();
        var stopped=new AtomicBoolean();
        String sample=switch (draftScenario.getSelectionModel().getSelectedIndex()) {
            case 1 -> "queued";
            case 2 -> "timeout";
            default -> "";
        };
        Consent consent;
        try {
            var ac=before.ac(selected);
            consent=serviceAtStart.fixture ? null : authorize("生成 JUnit 5 草稿",
                    selected+" · r"+ac.path("revision").asInt()+" · "+before.sid()+"\n"
                    +ac.path("text").asText()+"\n发送以下文件的已选片段\n"+ac.path("selectedPaths"));
        } catch (IOException e) { warn(e); return; }
        pending.put(token,stopped);
        pendingStatus();
        message("正在为 "+selected+" 请求草稿…",false);
        Thread.startVirtualThread(()->{
            try {
                JsonNode result=requestDraft(serviceAtStart,before,disk,selected,stopped,sample,consent);
                Platform.runLater(()->{
                    if (!finishDraft(token)) return;
                    if (!busy && Objects.equals(conditions.getValue(),selected)) displayDraft(result);
                    message("REVIEW_REQUIRED · "+selected+" 已生成，可从项目恢复。尚未写入或运行",false);
                });
            } catch (Exception e) {
                Platform.runLater(()->{ if (finishDraft(token)) warn(e); });
            }
        });
    }
    private void pendingStatus() {
        jobStatus.setText("等待中 "+pending.size()+" / 2");
        stopJobs.setDisable(pending.isEmpty());
    }
    private boolean finishDraft(UUID token) {
        if (pending.remove(token)==null) return false;
        pendingStatus();
        return true;
    }
    private void stopDrafts() {
        pending.values().forEach(flag->flag.set(true));
        pending.clear();
        pendingStatus();
        if (!busy) message("已取消本机等待",false);
    }
    private static JsonNode requestDraft(Api client,State state,Workspace ws,String selected,
                                          AtomicBoolean stopped,String sample,Consent consent) throws Exception {
        var fresh=client.load(state.project());
        if (!state.context().equals(fresh.context()) || !ws.snapshot(Workspace.Scope.SOURCE).hash().equals(state.hash()))
            throw new IOException("SNAPSHOT_CONFLICT · 请刷新并重新上传快照");
        Set<String> paths=new HashSet<>();
        for (var chunk:state.snapshot().path("chunks")) paths.add(chunk.path("path").asText());
        if (paths.isEmpty() || items(state.ac(selected).path("selectedPaths")).stream().anyMatch(p->!paths.contains(p.asText())))
            throw new IOException("请先上传包含所选源码的快照");
        if (stopped.get()) throw new IOException("CANCELLED");
        return client.draft(state,selected,stopped::get,sample,consent);
    }
    void displayDraft(JsonNode item) {
        draft=item;
        code.setText(item==null?"":item.path("code").asText());
        if (item==null) { draftInfo.setText("当前条件  ·  "+Objects.toString(conditions.getValue(),"未选择")); return; }
        draftInfo.setText((!sourceStale && state.current(item)?item.path("status").asText():"过期 · 禁止写入")+"   /   "+item.path("relativeTestPath").asText()
                +"\n"+item.path("acId").asText()+" · r"+item.path("revision").asInt()+" · 来源 "+item.path("sourceRefs"));
    }
    private void reject() {
        stopDrafts();
        drafts.getSelectionModel().clearSelection();
        displayDraft(null);
        message("已拒绝本次草稿 · 未写入、未运行",false);
    }
    private void selectMapping() {
        String id=mappingAc.getValue();
        if (id==null || state==null) return;
        JsonNode map=state.mapping(id);
        var ref=state.ref(id);
        keys.setText(String.join("\n",items(map.path("requiredTestcaseKeys")).stream().map(JsonNode::asText).toList()));
        mapInfo.setText("需求 r"+ref.revision()+"   ·   映射 v"+ref.mappingVersion()+"   ·   "
                +map.path("reviewer").asText("尚未确认"));
    }
    private void saveMapping() {
        String id=mappingAc.getValue(), who=reviewer.getText().strip();
        if (id==null || who.isBlank()) { message("请选择条件并填写确认人",true); return; }
        var ref=state.ref(id);
        var list=keys.getText().lines().filter(s->!s.isBlank()).toList();
        if (new HashSet<>(list).size()!=list.size() || list.stream().anyMatch(k->!k.matches("[^#\\s]+#.+") || k.length()>512)) {
            message("请检查重复项或 testcase key 格式",true); return;
        }
        if (!confirm("确认 "+id+" · r"+ref.revision()+" 的必需测试？",who+"\n"+(list.isEmpty()?"空映射 · 将缺少证据":String.join("\n",list)))) return;
        task("保存映射…",()->{
            client.post(state.base()+"/mappings",Map.of("acId",id,"revision",ref.revision(),"reviewer",who,
                    "requiredTestcaseKeys",list,"mappingVersion",ref.mappingVersion()));
            return load(ws,state.project());
        },loaded->install(loaded,id));
    }
    private void mappingHistory() {
        String key=mappingAc.getValue();
        if (key==null) return;
        task("查询映射历史…",()->client.get(state.base()+"/mappings/history?acId="+id(key)
                +"&revision="+state.ref(key).revision()),list->confirm("映射历史 · "+key,list.toPrettyString()));
    }

    private void prepare(Review.Action action) {
        boolean writing=action==Review.Action.WRITE;
        JsonNode chosen=writing?draft:null;
        task("检查审批对象…",()->{
            if (writing && sourceStale) throw new IOException("草稿已过期，请刷新并重新上传快照");
            if (writing && chosen==null) throw new IOException("请先选择待审核草稿");
            Review.Draft source=writing?state.checkedDraft(chosen):null;
            return new Review(ws,action,state.context(),source);
        },preview->{
            String body="项目  "+state.project()+"\n目录  "+ws.root()+"\n快照  "+state.sid()+"\n源码  "+state.hash()
                    +"\n测试  "+preview.suite()+"\n";
            for (var ref:preview.context().criteria()) body+=ref.acId()+" · r"+ref.revision()+" / 映射 v"+ref.mappingVersion()+"\n";
            if (!writing) {
                body+="\n测试清单\n";
                for (var file:preview.tests().files().entrySet()) body+=file.getKey()+"  "+file.getValue()+"\n";
            }
            body+=writing?"\n"+chosen.path("relativeTestPath").asText()+"\n"+chosen.path("draftHash").asText()+"\n"+code.getText()
                    :"\n仅执行 Maven -B -ntp test。请先审查项目自身的插件和测试。\n不会自动上传结果。";
            if (!confirm(writing?"批准写入此测试？":"批准运行当前测试套件？",body)) { message("已取消批准",false); return; }
            if (preview.overwriteRequired() && !confirm("目标已存在 · 单独确认覆盖",chosen.path("relativeTestPath").asText())) {
                message("已取消覆盖",false); return;
            }
            try {
                var approval=preview.approve(preview.overwriteRequired());
                if (writing) {
                    task("重新核对版本并写入…",()->{
                        preview.write(approval,client.load(state.project()).context());
                        return chosen.path("relativeTestPath").asText();
                    },file->{ message("已写入 "+file+" · 尚未运行",false); results.getChildren().clear(); });
                } else {
                    resetOutput();
                    task("正在运行 Maven test …",true,
                            ()->runner.runApprovedTest(approval,client.load(state.project()).context(),stopRequested::get),
                            this::finished);
                }
            } catch (IOException e) { warn(e); }
        });
    }
    MavenRunner.Result lastResult() { return last; }
    private void finished(MavenRunner.Result result) {
        last=result;
        var run=result.run();
        runInfo.setText(run.runStatus()+"   ·   退出码 "+run.exitCode()+"   ·   "+run.reports().size()+" 份 XML\n"+run.runId());
        output.setText("stdout\n"+result.stdout()+"\nstderr\n"+result.stderr());
        message(result.reason()+" · 本地运行记录，尚未获得验收判定",!run.complete());
    }
    private void upload() {
        if (last==null) { message("请先运行本地测试",true); return; }
        var run=last.run();
        if (run.runStatus().equals("CANCELLED")) { message("已取消的运行不能上传",true); return; }
        String preview=JSON.valueToTree(run).toPrettyString();
        if (!confirm("上传当次 XML 与运行元数据？请检查个人信息",preview)) { message("未上传",false); return; }
        Consent consent;
        try {
            consent=client.fixture || !explain.isSelected() ? null : authorize("解释验收结果",
                    "逐条发送验收条件 ID、快照 ID、运行 ID、判定、原因码和证据 ID。");
        } catch (IOException e) { warn(e); return; }
        task("上传运行证据…",()->{
            var now=client.load(state.project());
            if (!now.sid().equals(run.snapshotId()) || !now.context().criteria().equals(run.criteria()))
                throw new IOException("SNAPSHOT_CONFLICT · 映射或条件已变更");
            var data=client.submitRun(state.base(),run,consent);
            return render(data,now);
        },cards->{ showResults(cards); message("已返回本次报告",false); });
    }
    record Card(String status,String detail,boolean stale) {}
    private List<Card> render(JsonNode data,State now) throws Exception {
        List<Card> cards=new ArrayList<>();
        for (var r:data) {
            boolean stale=!client.fixture && !now.reportCurrent(r,ws);
            var ref=now.ref(r.path("acId").asText());
            String status=r.path("status").asText();
            if (!Set.of("VERIFIED","FAILED","NEEDS_EVIDENCE").contains(status)) status="NEEDS_EVIDENCE";
            if (!client.fixture && "VERIFIED".equals(status) && (ref.mappingVersion()==0
                    || now.mapping(ref.acId()).path("requiredTestcaseKeys").isEmpty() || r.path("evidenceIds").isEmpty()))
                status="NEEDS_EVIDENCE";
            String detail=r.path("acId").asText()+"  /  r"+r.path("revision").asInt()+"  ·  映射 v"+r.path("mappingVersion").asText("?")
                    +"  ·  "+r.path("runId").asText()+"\n"+r.path("explanation").asText()
                    +"\n原因 "+r.path("reasonCodes")+"   证据 "+r.path("evidenceIds")
                    +"\n"+r.path("startedAt").asText("时间未知")+" — "+r.path("endedAt").asText("时间未知");
            cards.add(new Card(status,detail,stale));
        }
        return cards;
    }
    private void reports() {
        results.getChildren().clear();
        String sample=switch (scenario.getSelectionModel().getSelectedIndex()) {
            case 1 -> "failed";
            case 2 -> "missingEvidence";
            default -> "";
        };
        task("读取验收报告…",()->render(client.request(state.base()+"/acceptance-reports",null,sample),
                client.load(state.project())),this::showResults);
    }
    private void showResults(List<Card> cards) {
        if (page!=5) show(5,false);
        results.getChildren().clear();
        if (cards.isEmpty()) results.getChildren().add(label("暂无验收报告。请先上传本次运行证据。","sub"));
        for (var c:cards) {
            String heading=(client.fixture?"固定样例 · ":c.stale()?"过期 · 仅历史 · ":"")+c.status();
            Label tag=label(heading,"badge");
            tag.getStyleClass().add(c.stale()?"stale":c.status());
            results.getChildren().addAll(tag,label(c.detail(),"detail"),new Separator());
        }
    }
}
