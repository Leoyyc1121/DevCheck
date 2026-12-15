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
    private static final int PROJECT=0, REQUIREMENTS=1, REVIEW=2, RUN=4, SETTINGS=6, GIT=7;
    private static final Map<Integer,String> names=Map.of(
            PROJECT,"连接项目",REQUIREMENTS,"输入需求",REVIEW,"审核测试",RUN,"运行与结果",GIT,"Git 变更",SETTINGS,"模型设置");
    private static final Map<Integer,String> cues=Map.of(
            PROJECT,"打开受信任的本地 Maven 项目。",REQUIREMENTS,"描述期望的行为，选择相关源码。",
            REVIEW,"选择一条或多条需求生成测试。确认代码和勾选的方法后再写入。",
            RUN,"本地运行 Maven，确认上传本次报告后查看逐条结果。",
            GIT,"比较所选分支与当前工作区。查看改动后，可授权 AI 解释功能和架构变化。",
            SETTINGS,"模型连接与业务授权分开设置。");
    private final List<Button> nav = new ArrayList<>();
    private final Map<Integer,Node> pages = new LinkedHashMap<>();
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
    private final TextField ac = input("ac","编号可留空，自动生成"), reviewer = input("reviewer","可选确认人，默认本机用户");
    private final TextArea description = area("description",3,true), code = area("code",10,false);
    private final TextArea keys = area("keys",2,true), output = area("output",8,false);
    private final MethodPicker picker=new MethodPicker();
    private final DraftBoard board=new DraftBoard(this::openDraft,error->message(error,true));
    private final Label requirement=label("","criterionText");
    private final TitledPane advanced=new TitledPane();
    private final Button separate=button("separate","生成独立类名",false,this::separateDraft);
    private final VBox draftBox=new VBox(8);
    private final Label conflict=label("","missingSource");
    private Review.Draft variant;
    private final Button write=button("write","确认并写入测试",true,()->prepare(Review.Action.WRITE));
    private final TitledPane runLog=new TitledPane();
    private final TitledPane tools=new TitledPane();
    private final Button generateButton=button("generate","生成测试",true,this::generate);
    private boolean installing, updatingHistory;
    private final ListView<String> sources = new ListView<>();
    private final ComboBox<String> scenario = combo("scenario");
    private final Label draftInfo = label("请求草稿，或从项目中恢复。","sub"), mapInfo = label("","sub");
    private final Label runInfo = label("尚未运行","sub");
    private final VBox results = new VBox(10);
    private final AtomicBoolean stopRequested = new AtomicBoolean();
    private final Button cancel = button("cancel","取消等待",false,()->{ stopRequested.set(true); message("取消中…",false); });
    private final ProgressIndicator progress = new ProgressIndicator();
    private record DraftJob(UUID key,Api api, State state, Workspace disk,String ac,
                            AtomicBoolean stopped,String scenario,Consent consent) {}
    private final Map<UUID,DraftJob> pending = new LinkedHashMap<>();
    private final ArrayDeque<DraftJob> queue = new ArrayDeque<>();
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
        b.setMnemonicParsing(false);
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
        var box = new VBox(10);
        if(!header.isEmpty())box.getChildren().add(label(header,"heading"));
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
        var side = new VBox(4,logo);
        side.getStyleClass().add("sidebar");
        side.setPrefWidth(198);
        side.setMinWidth(198);
        project.setMaxHeight(54);
        side.getChildren().add(label("验收工作台","eyebrow"));
        int sequence=0;
        for (int i:new int[]{PROJECT,REQUIREMENTS,REVIEW,RUN,GIT,SETTINGS}) {
            int index=i;
            if(i==GIT)side.getChildren().add(label("其他工具","eyebrow"));
            String prefix=switch (i) {
                case PROJECT -> "⌂     ";
                case SETTINGS -> "⚙     ";
                case GIT -> "⑂     ";
                default -> "0"+(++sequence)+"     ";
            };
            Button link = button("nav"+i,prefix+names.get(i),false,()->show(index));
            link.setMaxWidth(Double.MAX_VALUE);
            link.getStyleClass().setAll("button","nav");
            nav.add(link);
            side.getChildren().add(link);
        }
        side.getChildren().addAll(spacer(),label("当前项目","eyebrow"),project,label("Java 21  /  Maven  /  JUnit 5","tagline"));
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
        pages.put(PROJECT,new VBox(16,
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
                folder));
        conditions.setPromptText("新需求");
        conditions.setConverter(new javafx.util.StringConverter<>() {
            public String fromString(String text){return text;}
            public String toString(String id) {
                return id==null || state==null ? "" : id+"  ·  "+state.ac(id).path("text").asText().replaceAll("\\s+"," ");
            }
        });
        conditions.setOnAction(e->selectCondition());
        sources.setId("sources");
        sources.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        sources.setPrefHeight(148);
        sources.setPlaceholder(label("暂无可选文件","sub"));
        description.setPromptText("例如：折扣不能超过 5000 分，超出时应拒绝。");
        var details=collapsed("编号与快照选项",new VBox(8,ac,version,
                button("snapshot","预览并上传快照",false,this::snapshot)));
        details.setId("sourceDetails");
        pages.put(REQUIREMENTS,card("想验证什么？",
                row(conditions,button("newAc","＋ 新需求",false,this::clearAc)),
                description,label("关联源码  ·  Ctrl / ⌘ 多选，最多 8 个文件、共 32 KiB","sub"),sources,
                details,row(button("saveGenerate","保存并生成测试  →",true,()->save(true)),
                        button("save","只保存需求",false,()->save(false)),spacer(),
                button("nextDraft","批量生成与审核",false,()->show(REVIEW)))));
        drafts.setPromptText("查看历史测试代码");
        drafts.getSelectionModel().selectedIndexProperty().addListener((o,previous,index)->{
            int i=index.intValue();
            if (!updatingHistory && i>=0 && i<savedDrafts.size()) displayDraft(savedDrafts.get(i));
        });
        draftScenario.getItems().addAll("样例 · 正常","样例 · 排队","样例 · 超时");
        draftScenario.getSelectionModel().selectFirst();
        jobStatus.setId("jobStatus");
        pendingStatus();
        mappingAc.setPromptText("选择当前审核的需求");
        mappingAc.setOnAction(e->{
            if(installing || state==null || mappingAc.getValue()==null)return;
            if(!Objects.equals(mappingAc.getValue(),conditions.getValue())) {
                conditions.setValue(mappingAc.getValue());
                selectCondition();
            }
        });
        keys.setPromptText("可选。补充无法自动识别的 XML 用例，每行一个 类名#用例名");
        advanced.setId("moreMethods");
        advanced.setAnimated(false);
        advanced.setText("更多选项");
        advanced.setContent(new VBox(8,reviewer,keys,mapInfo));
        advanced.setExpanded(false);
        draftBox.managedProperty().bind(draftBox.visibleProperty());
        draftBox.setVisible(false);
        code.setWrapText(true);
        separate.managedProperty().bind(separate.visibleProperty());
        separate.setVisible(false);
        conflict.managedProperty().bind(conflict.visibleProperty());
        var reject=button("reject","拒绝草稿",false,this::reject);
        reject.visibleProperty().bind(draftBox.visibleProperty());
        reject.managedProperty().bind(reject.visibleProperty());
        draftBox.getChildren().setAll(draftInfo,code,conflict);
        var mapping=button("map","保存关联",false,this::saveMapping);
        write.managedProperty().bind(write.visibleProperty());write.setVisible(false);
        mapping.visibleProperty().bind(write.visibleProperty().not());
        mapping.managedProperty().bind(mapping.visibleProperty());
        requirement.setId("requirement");
        var batchBar=row(board.choose,generateButton,stopJobs);
        var activity=row(draftScenario,jobStatus);
        activity.managedProperty().bind(draftScenario.visibleProperty().or(jobStatus.visibleProperty()));
        mappingAc.setConverter(conditions.getConverter());
        pages.put(REVIEW,card("",batchBar,activity,board.progress,new Separator(),
                row(mappingAc,drafts),requirement,draftBox,picker,
                row(mapping,write,reject,separate,spacer(),button("nextRun","运行与结果  →",false,()->show(RUN))),
                advanced));
        scenario.getItems().addAll("通过 · 样例","失败 · 样例","缺少证据 · 样例");
        scenario.getSelectionModel().selectFirst();
        results.setId("results");
        runLog.setText("查看 Maven 输出");runLog.setContent(output);runLog.setExpanded(false);
        tools.setText("查看本次证据");tools.setExpanded(false);
        pages.put(RUN,new VBox(12,card("本地测试",
                row(button("run","审核并运行",true,()->prepare(Review.Action.RUN)),
                button("upload","上传报告看结果",false,this::upload),spacer(),
                button("reports","刷新结果",false,this::reports)),runInfo,runLog),
                card("验收结果",scenario,results,tools)));
        pages.put(SETTINGS,modelPage());
        pages.put(GIT,changes.view());
    }

    static TitledPane collapsed(String title,Node body) {
        var pane=new TitledPane(title,body);
        pane.setExpanded(false);
        pane.setAnimated(false);
        return pane;
    }

    private final ComboBox<String> access = combo("access");
    private final CheckBox explain = new CheckBox("上传报告时请求 AI 分析");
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
        stopDrafts();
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
        title.setText(names.get(index));
        hint.setText(cues.get(index));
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
        if (index==RUN && query && !busy && (last==null || !results.getChildren().isEmpty())) reports();
        if(index==SETTINGS) message("密钥仅在本次客户端会话中使用",false);
        else if (index!=RUN && !busy && state!=null) message("当前项目 · "+state.info().path("project").path("name").asText(),false);
    }
    private void setBusy(boolean value,boolean cancellable) {
        busy=value;
        pages.values().forEach(node->node.setDisable(value));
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
        board.reset(); picker.reset(); requirement.setText(""); advanced.setExpanded(false);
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
        resetRun();
    }
    private void resetRun() {
        output.clear();
        runInfo.setText("尚未运行");
        results.getChildren().clear();
        last=null;
        tools.setContent(null);tools.setVisible(false);tools.setManaged(false);
        runLog.setExpanded(false);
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
        installing=true;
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
        installing=false;
        board.bind(state,conditions.getValue());
        picker.reset();
        picker.load(ws,last);
        updateHistory(items(state.drafts()));
        displayDraft(null);
        results.getChildren().clear();
        tools.setVisible(false);tools.setManaged(false);
        draftScenario.setVisible(client.fixture);
        draftScenario.setManaged(client.fixture);
        scenario.setVisible(client.fixture);
        scenario.setManaged(client.fixture);
        message(sourceStale?"源码已变更 · 请重新上传快照":"已同步 · "+ids.size()+" 条需求",sourceStale);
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
        mappingAc.getSelectionModel().clearSelection();
        if(state!=null && !installing) {
            board.focus(null);
            displayDraft(null);
        }
        var javaFiles=sources.getItems().stream().filter(p->p.endsWith(".java")).toList();
        if(javaFiles.size()==1) sources.getSelectionModel().select(javaFiles.getFirst());
    }
    private void selectCondition() {
        String id=conditions.getValue();
        if (id==null || state==null) return;
        JsonNode c=state.ac(id);
        if(!installing && page==REQUIREMENTS) {
            board.focus(id);
            message("已选择 "+id,false);
        }
        if(!installing) drafts.getSelectionModel().clearSelection();
        ac.setText(id);
        ac.setEditable(false);
        description.setText(c.path("text").asText());
        version.setText("修订 r"+c.path("revision").asInt()+"   ·   快照 "+(state.sid().isBlank()?"尚未上传":state.sid()));
        sources.getSelectionModel().clearSelection();
        for (var path:c.path("selectedPaths")) sources.getSelectionModel().select(path.asText());
        mappingAc.setValue(id);
        displayDraft(null);
    }
    private String nextId() {
        int n=1;
        while(!state.ac("AC-"+n).isNull()) n++;
        return "AC-"+n;
    }
    private void save(boolean createTests) {
        if(!pending.isEmpty()){message("请先等待本轮生成结束，或在审核页停止等待。",true);return;}
        String id=ac.getText().isBlank()?nextId():ac.getText().strip(), text=description.getText().strip();
        if (id.isBlank() || id.length()>128 || id.contains("/") || text.isBlank()) {
            message("请输入有效的条件编号和非空内容",true); return;
        }
        if (ac.isEditable() && !state.ac(id).isNull()) { message("编号已存在，请选择已有条件后编辑",true); return; }
        int rev=ac.isEditable()?0:state.ref(id).revision();
        List<String> paths=List.copyOf(sources.getSelectionModel().getSelectedItems());
        if(createTests && paths.isEmpty()){message("请先选择这条需求对应的源码文件",true);return;}
        if(createTests && rev>0 && text.equals(state.ac(id).path("text").asText())
                && new HashSet<>(paths).equals(new HashSet<>(items(state.ac(id).path("selectedPaths")).stream().map(JsonNode::asText).toList()))) {
            board.focus(id);
            show(REVIEW);
            generate();
            return;
        }
        task("保存需求版本…",()->{
            if (!paths.isEmpty()) ws.select(paths);
            client.post(state.base()+"/criteria",Map.of("acId",id,"text",text,"expectedRevision",rev,"selectedPaths",paths));
            return load(ws,state.project());
        },loaded->{
            install(loaded,id);
            if(createTests){show(REVIEW);generate();return;}
            message(client.fixture?"固定样例只读 · 返回预设条件":paths.isEmpty()?"已保存，请先选择源码再生成测试":"需求已保存，可继续添加或进入审核测试",false);
        });
    }
    private void snapshot() {
        snapshot(List.copyOf(sources.getSelectionModel().getSelectedItems()),List.of());
    }
    private void snapshot(List<String> chosen,List<String> batch) {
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
            },loaded->{
                install(loaded,selected);
                if(!batch.isEmpty()) {
                    board.setSelection(batch);
                    enqueue(batch);
                }
            });
        });
    }
    private void generate() {
        List<String> ids=board.selected();
        if(ids.isEmpty()) { message("请勾选需求，并为每条需求关联源码",true);return; }
        if(!client.fixture && (!pending.isEmpty() || !queue.isEmpty())) {
            message("还有测试正在生成，请等待或取消本轮",true);return;
        }
        var required=new LinkedHashSet<String>();
        for(String id:ids) {
            var files=state.ac(id).path("selectedPaths");
            if(!client.fixture && files.isEmpty()){message(id+" 未关联源码，请在输入需求页选择并保存",true);return;}
            files.forEach(p->required.add(p.asText()));
        }
        var uploaded=new HashSet<String>();
        state.snapshot().path("chunks").forEach(c->uploaded.add(c.path("path").asText()));
        if(!client.fixture && (sourceStale || state.sid().isBlank() || !uploaded.containsAll(required))) {
            if(required.size()>8){message("本次需要超过 8 个文件，请分批选择需求",true);return;}
            snapshot(List.copyOf(required),ids);
        } else enqueue(ids);
    }

    private void enqueue(List<String> ids) {
        String sample=switch (draftScenario.getSelectionModel().getSelectedIndex()) {
            case 1 -> "queued";
            case 2 -> "timeout";
            default -> "";
        };
        Consent consent;
        try {
            var scope=new StringBuilder("共 "+ids.size()+" 项，每项各请求一次，最多同时执行 2 项。\n快照 "+state.sid()+"\n");
            for(String id:ids) {
                var item=state.ac(id);
                scope.append("\n").append(id).append(" · r").append(state.ref(id).revision())
                        .append("\n").append(item.path("text").asText()).append("\n")
                        .append(item.path("selectedPaths")).append("\n");
            }
            consent=client.fixture?null:authorize("生成 JUnit 5 测试",scope.toString());
        } catch(IOException e){warn(e);return;}
        displayDraft(null);
        if(pending.isEmpty())board.clearTasks();
        for(String id:ids) {
            queue.addLast(new DraftJob(UUID.randomUUID(),client,state,ws,id,new AtomicBoolean(),sample,consent));
            board.update(id,"排队中",null);
        }
        processQueue();
    }

    private void processQueue() {
        while(pending.size()<2 && !queue.isEmpty()) {
            DraftJob job=queue.removeFirst();
            pending.put(job.key(),job);
            board.update(job.ac(),"生成中",null);
            Thread.startVirtualThread(()->{
                try {
                    var result=requestDraft(job.api(),job.state(),job.disk(),job.ac(),job.stopped(),job.scenario(),job.consent());
                    Platform.runLater(()->finish(job,result,null));
                } catch(Exception error){Platform.runLater(()->finish(job,null,error));}
            });
        }
        pendingStatus();
    }

    private void finish(DraftJob job,JsonNode result,Exception error) {
        if(pending.remove(job.key())==null)return;
        if(error!=null){
            board.update(job.ac(),errorText(error),null);
            warn(error);
        }else{
            var history=new ArrayList<>(savedDrafts);
            history.removeIf(d->d.path("draftId").equals(result.path("draftId")));
            history.add(0,result);
            updateHistory(history);
            board.update(job.ac(),"查看草稿",result);
            if(!busy && page==REVIEW && draft==null &&
                    (Objects.equals(job.ac(),conditions.getValue()) || !board.selected().contains(conditions.getValue()) || board.selected().size()==1))
                openDraft(result);
            if(draft!=null) showConflict();
            if(page==REVIEW)message(job.ac()+" 已生成，尚未写入或运行",false);
        }
        processQueue();
    }

    private void pendingStatus() {
        jobStatus.setText("等待中 "+pending.size()+" / 2"+(queue.isEmpty()?"":"   ·   排队 "+queue.size()));
        stopJobs.setDisable(pending.isEmpty() && queue.isEmpty());
        boolean working=!stopJobs.isDisabled();
        stopJobs.setVisible(working);stopJobs.setManaged(working);
        jobStatus.setVisible(working);jobStatus.setManaged(working);
        generateButton.setDisable(working && client!=null && !client.fixture);
        board.choose.setDisable(working);
    }

    private void stopDrafts() {
        for(var job:pending.values()){
            job.stopped().set(true);
            board.update(job.ac(),"已停止等待，可刷新历史",null);
        }
        for(var job:queue)board.update(job.ac(),"已取消",null);
        queue.clear();pending.clear();
        pendingStatus();
        if(!busy)message("已取消本机等待",false);
    }

    private void updateHistory(List<JsonNode> history) {
        updatingHistory=true;
        try {
            savedDrafts=List.copyOf(history);
            drafts.getSelectionModel().clearSelection();
            int[] index={history.size()};
            drafts.getItems().setAll(history.stream().map(d->(!sourceStale && state.current(d)?"":"过期 · ")
                    +"历史测试 "+index[0]--+" · "+d.path("acId").asText()+" · r"+d.path("revision").asInt()
                    +" · "+d.path("relativeTestPath").asText().replaceFirst(".*/","")).toList());
            if(draft!=null && history.contains(draft))drafts.getSelectionModel().select(history.indexOf(draft));
        } finally {updatingHistory=false;}
    }

    private void openDraft(JsonNode item) {
        if(item==null)return;
        drafts.getSelectionModel().select(savedDrafts.indexOf(item));
        if(draft!=item)displayDraft(item);
        message("正在审核 "+item.path("acId").asText()+" · 请核对测试和关联方法",false);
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
        if(!installing && item==null && drafts.getValue()!=null) drafts.getSelectionModel().clearSelection();
        if(item!=null && !Objects.equals(mappingAc.getValue(),item.path("acId").asText())){
            String id=item.path("acId").asText();
            if(mappingAc.getItems().contains(id)) {
                installing=true;
                try {
                    mappingAc.setValue(id);
                    conditions.setValue(id);
                    selectCondition();
                } finally { installing=false; }
            }
        }
        draft=item;variant=null;
        String active=mappingAc.getValue();
        String text=item==null?"":item.path("code").asText();
        code.setText(text);
        draftBox.setVisible(item!=null);
        write.setVisible(item!=null);
        boolean valid=item!=null && !sourceStale && state.current(item)
                && Objects.equals(item.path("acId").asText(),active);
        write.setDisable(!valid);
        requirement.setText(active==null||state==null?"请先保存一条需求":state.ac(active).path("text").asText());
        draftInfo.setText(item==null?"":(valid?"待审核":"过期 · 禁止写入")+"   /   "+item.path("relativeTestPath").asText());
        draftInfo.setTooltip(item==null?null:new Tooltip(item.path("acId").asText()+" · r"+item.path("revision").asInt()
                +" · 来源 "+item.path("sourceRefs")));
        selectMapping();
        showConflict();
    }

    private void showConflict() {
        if(draft==null){separate.setVisible(false);return;}
        String path=draft.path("relativeTestPath").asText();
        boolean collision=variant==null && savedDrafts.stream().anyMatch(d->state.current(d)
                && path.equals(d.path("relativeTestPath").asText()) && !d.path("acId").equals(draft.path("acId")));
        conflict.setText(collision?"其他需求也使用此文件名。请生成独立类名再写入，以免替换其他测试。":"");
        conflict.setVisible(collision);
        separate.setVisible(variant==null && !sourceStale && state.current(draft));
        if(collision)write.setDisable(true);
    }

    private void separateDraft() {
        try {
            if(draft==null)return;
            variant=TestCatalog.separate(state.checkedDraft(draft),draft.path("acId").asText());
            code.setText(variant.code());
            draftInfo.setText("独立测试预览 · 仅修改类名和文件名，原始草稿仍在历史中\n"+variant.path());
            write.setDisable(false);
            selectMapping();showConflict();
            message("独立类名已预览，确认前不会写入文件",false);
        } catch(IOException e){warn(e);}
    }

    private void reject() {
        drafts.getSelectionModel().clearSelection();
        displayDraft(null);
        message("已拒绝本次草稿 · 未写入、未运行",false);
    }

    private void selectMapping() {
        String id=mappingAc.getValue();
        keys.clear();
        if(id==null || state==null) {picker.select(List.of(),null);mapInfo.setText("");return;}
        JsonNode map=state.mapping(id);
        var ref=state.ref(id);
        var saved=items(map.path("requiredTestcaseKeys")).stream().map(JsonNode::asText).toList();
        picker.select(saved,draft==null || !state.current(draft) || sourceStale ? null : code.getText());
        mapInfo.setText("需求 r"+ref.revision()+"   ·   映射 v"+ref.mappingVersion()+"   ·   "
                +map.path("reviewer").asText("尚未确认"));
    }

    private record Binding(String id,int revision,int version,List<String> tests,String reviewer) {
        String description() {
            return id+"  ·  需求 r"+revision+"  ·  "+reviewer+"\n"
                    +(tests.isEmpty()?"没有勾选测试，此需求会缺少验证证据。":String.join("\n",tests));
        }
    }
    private Binding binding() throws IOException {
        String id=mappingAc.getValue();
        if(id==null) throw new IOException("请先选择需求");
        var ref=state.ref(id);
        var list=new ArrayList<>(picker.keys());
        keys.getText().lines().filter(s->!s.isBlank()).forEach(list::add);
        if(new HashSet<>(list).size()!=list.size() || list.stream().anyMatch(k->!k.matches("[^#\\s]+#.+")))
            throw new IOException("存在重复测试或名称格式有误，请检查勾选项与补充用例");
        String who=reviewer.getText().strip();
        return new Binding(id,ref.revision(),ref.mappingVersion(),List.copyOf(list),who.isEmpty()?"本机用户":who);
    }

    private void persist(Binding binding) throws Exception {
        client.post(state.base()+"/mappings",Map.of("acId",binding.id(),"revision",binding.revision(),
                "requiredTestcaseKeys",binding.tests(),"reviewer",binding.reviewer(),"mappingVersion",binding.version()));
    }

    private void saveMapping() {
        if(!pending.isEmpty()){message("请等本轮生成结束再保存",true);return;}
        try {
            Binding choice=binding();
            if(!confirm("确认关联的测试方法？",choice.description()))return;
            task("保存关联…",()->{
                persist(choice);
                return load(ws,state.project());
            },loaded->install(loaded,choice.id()));
        } catch(IOException e){warn(e);}
    }

    private void prepare(Review.Action action) {
        boolean writing=action==Review.Action.WRITE;
        if(writing && !pending.isEmpty()){message("请等本轮生成结束，再逐份审核写入",true);return;}
        JsonNode chosen=writing?draft:null;
        Binding choice;
        try {choice=writing?binding():null;} catch(IOException e){warn(e);return;}
        Review.Draft localVariant=variant;
        task("检查审批对象…",()->{
            if (writing && sourceStale) throw new IOException("草稿已过期，请刷新并重新上传快照");
            if (writing && chosen==null) throw new IOException("请先选择待审核草稿");
            Review.Draft source=writing?state.checkedDraft(chosen):null;
            if(writing && !choice.id().equals(chosen.path("acId").asText()))
                throw new IOException("当前需求与草稿不一致，请重新选择草稿");
            if(localVariant!=null && writing) {
                if(!TestCatalog.separate(source,choice.id()).equals(localVariant)) throw new IOException("预览已变更");
                source=localVariant;
            }
            return new Review(ws,action,state.context(),source);
        },preview->{
            String target=writing?(localVariant==null?chosen.path("relativeTestPath").asText():localVariant.path()):"";
            String body="项目  "+state.project()+"\n目录  "+ws.root()+"\n快照  "+state.sid()+"\n源码  "+state.hash()
                    +"\n测试  "+preview.suite()+"\n";
            if(!writing)for (var ref:preview.context().criteria()) body+=ref.acId()+" · r"+ref.revision()+" / 映射 v"+ref.mappingVersion()+"\n";
            if (!writing) {
                body+="\n测试清单\n";
                for (var file:preview.tests().files().entrySet()) body+=file.getKey()+"  "+file.getValue()+"\n";
            }
            if(writing) {
                body=choice.description()+"\n"+requirement.getText()+"\n\n写入文件 "+target+"\n"
                        +code.getText()+"\n\n版本核对\n"+body;
            } else body+="\n仅执行 Maven -B -ntp test。请先审查项目自身的插件和测试。\n不会自动上传结果。";
            if (!confirm(writing?"确认写入并保存勾选的测试？":"批准运行当前测试套件？",body)) { message("已取消批准",false); return; }
            if (preview.overwriteRequired() && !confirm("目标已存在 · 单独确认覆盖",target+"\n如需同时保留两个文件，请取消后选择生成独立类名。")) {
                message("已取消覆盖",false); return;
            }
            try {
                var approval=preview.approve(preview.overwriteRequired());
                if (writing) {
                    task("重新核对版本并写入…",()->{
                        preview.write(approval,client.load(state.project()).context());
                        try {
                            var existing=items(state.mapping(choice.id()).path("requiredTestcaseKeys"))
                                    .stream().map(JsonNode::asText).toList();
                            if(!new HashSet<>(existing).equals(new HashSet<>(choice.tests()))) persist(choice);
                            return load(ws,state.project());
                        } catch(Exception error) {
                            throw new IOException("文件已写入，关联状态未确认。请刷新后核对已有测试，勿重复写入。",error);
                        }
                    },loaded->{
                        if(!loaded.remote().project().equals(state.project()))return;
                        state=loaded.remote();
                        picker.load(ws,null);
                        selectMapping();
                        picker.select(choice.tests(),null);
                        draftInfo.setText("已写入 · "+target);
                        board.update(choice.id(),"已写入",chosen);
                        resetRun();
                        message("已写入 "+target+" · 已关联 "+choice.tests().size()+" 项测试，尚未运行",false);
                    });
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
        picker.load(ws,result);
        var run=result.run();
        String outcome=switch(run.runStatus()){
            case "FINISHED" -> "运行结束";
            case "TIMEOUT" -> "运行超时，请检查耗时测试";
            case "CANCELLED" -> "已取消";
            default -> "运行不完整 · "+run.runStatus();
        };
        runInfo.setText(outcome+"   ·   退出码 "+run.exitCode()+"   ·   "+run.reports().size()+" 份报告");
        runInfo.setTooltip(new Tooltip(run.runId()));
        output.setText("stdout\n"+result.stdout()+"\nstderr\n"+result.stderr());
        runLog.setExpanded(!run.complete());
        message(result.reason()+" · 请点击「上传报告看结果」",!run.complete());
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
                    "最多调用 "+run.criteria().size()+" 次。每条发送本次需求原文、条件 / 快照 / 运行及证据 ID、"
                    +"判定、原因码和最多 12 项测试方法名、结果、数值或布尔断言、异常类型与测试位置。"
                    +"\n不发送源码、原始 XML、参数、日志和堆栈。请确认需求及上述信息可分享。"
                    +"\n\n"+String.join("\n",run.criteria().stream().map(c ->
                            c.acId()+" · "+state.ac(c.acId()).path("text").asText()).toList()));
        } catch (IOException e) { warn(e); return; }
        task("上传运行证据…",()->{
            var now=client.load(state.project());
            if (!now.sid().equals(run.snapshotId()) || !now.context().criteria().equals(run.criteria()))
                throw new IOException("SNAPSHOT_CONFLICT · 映射或条件已变更");
            var data=client.submitRun(state.base(),run,consent);
            return render(data,now);
        },cards->{
            showResults(cards);
            long count=cards.stream().filter(c->!c.analysis().isBlank()).count();
            message(consent==null?"已返回本次报告":"AI 分析 "+count+" / "+cards.size()
                    +(count<cards.size()?" · 其余需求仅显示测试证据":" · 判定依据为本次测试证据"),false);
        });
    }
    record Card(String status,String id,String heading,String description,String detail,boolean stale,
                String analysis,String nextStep) {}
    private List<Card> render(JsonNode data,State now) throws Exception {
        List<Card> cards=new ArrayList<>();
        var latest=new LinkedHashMap<String,JsonNode>();
        for(var row:data) latest.put(row.path("acId").asText(),row);
        boolean check=!client.fixture && !latest.isEmpty();
        String sourceHash=check?ws.snapshot(Workspace.Scope.SOURCE).hash():"";
        String testHash=check?ws.snapshot(Workspace.Scope.TEST).hash():"";
        for (var r:latest.values()) {
            boolean stale=check && !now.reportCurrent(r,sourceHash,testHash);
            var ref=now.ref(r.path("acId").asText());
            String status=r.path("status").asText();
            if (!Set.of("VERIFIED","FAILED","NEEDS_EVIDENCE").contains(status)) status="NEEDS_EVIDENCE";
            if (!client.fixture && "VERIFIED".equals(status) && (ref.mappingVersion()==0
                    || now.mapping(ref.acId()).path("requiredTestcaseKeys").isEmpty() || r.path("evidenceIds").isEmpty()))
                status="NEEDS_EVIDENCE";
            String id=r.path("acId").asText();
            String title=ref.revision()==r.path("revision").asInt()?now.ac(id).path("text").asText():"历史需求 r"+r.path("revision").asText();
            String explanation=r.path("explanation").asText();
            String description=explanation.split("\n确定性判定 ",2)[0];
            if(!explanation.contains("\n确定性判定 ") || !status.equals(r.path("status").asText()))
                description=legacyReason(status,r);
            String detail=id+"  /  r"+r.path("revision").asInt()+"  ·  关联 v"+r.path("mappingVersion").asText("?")
                    +"  ·  "+r.path("runId").asText()+"\n"+explanation
                    +"\n原因 "+r.path("reasonCodes")+"   证据 "+r.path("evidenceIds")
                    +"\n"+r.path("startedAt").asText("时间未知")+" — "+r.path("endedAt").asText("时间未知");
            var ai=r.path("modelAnalysis");
            boolean current=!client.fixture && !stale && status.equals(r.path("status").asText())
                    && ai.path("analysis").isTextual() && ai.path("nextStep").isTextual();
            cards.add(new Card(status,id,title,description,detail,stale,
                    current?ai.path("analysis").asText():"",current?ai.path("nextStep").asText():""));
        }
        return cards;
    }
    private static String legacyReason(String status, JsonNode report) {
        if("VERIFIED".equals(status))return "这次运行中，对应的必需测试均通过。";
        if("FAILED".equals(status))return "关联测试失败。旧报告没有保存具体断言，请查看该次 Maven 输出或重新运行。";
        return report.path("reasonCodes").toString().contains("NO_MAPPING")?
                "尚未关联测试，请在审核页选择测试方法。":"本次证据不完整，请检查本地输出和测试关联。";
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
        if(page!=RUN)show(RUN,false);
        results.getChildren().clear();
        var evidence=new VBox(10);
        for (var c:cards) {
            String heading=(client.fixture?"固定样例 · ":c.stale()?"过期 · 仅历史 · ":"")+c.status();
            String verdict=switch(c.status()){
                case "VERIFIED" -> "已通过";
                case "FAILED" -> "未通过";
                default -> "缺少证据";
            };
            Label tag=label(c.stale()?"需重测":client.fixture?heading:verdict,"badge");
            tag.setTooltip(new Tooltip(heading));
            tag.getStyleClass().add(c.stale()?"stale":c.status());
            evidence.getChildren().addAll(label(heading+" · "+c.detail(),"detail"),new Separator());
            String reason=c.stale()?"需求、关联或文件已变更，旧结果不能证明当前版本。请核对后重新运行。":c.description();
            results.getChildren().addAll(row(tag,label(c.id()+"   "+c.heading(),"criterionText")),
                    label(reason,"detail"));
            if (!c.analysis().isBlank() && !c.nextStep().isBlank()) {
                var notes=new VBox(4,label("AI 分析    "+c.analysis(),"analysisText"),
                        label("下一步     "+c.nextStep(),"nextCheck"));
                notes.getStyleClass().add("analysisBox");
                results.getChildren().add(notes);
            }
            results.getChildren().add(new Separator());
        }
        if(cards.isEmpty())results.getChildren().add(label("运行并上传测试报告后，这里会显示每条需求的结果。","sub"));
        tools.setContent(evidence);tools.setExpanded(false);
        tools.setVisible(!cards.isEmpty());tools.setManaged(!cards.isEmpty());
    }
}
