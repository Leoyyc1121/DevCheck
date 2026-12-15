package edu.devcheck.desktop;

import edu.devcheck.local.*;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.image.PixelFormat;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javax.imageio.ImageIO;
import static org.junit.jupiter.api.Assertions.*;

/** Opt-in, requires a graphical session. All writes go to a fresh copy of the demo. */
class WorkbenchIT {
    private static Stage stage;
    private static Workbench app;
    private static final boolean REAL=Boolean.getBoolean("dc.real");
    private static final Path ARTIFACTS=Path.of("target","workflow",REAL?"real":"fixture");
    private static final String SOURCE="src/main/java/demo/Price.java";
    private static final String TEST="src/test/java/demo/PriceTest.java";
    @TempDir Path dir;

    private static com.sun.net.httpserver.HttpServer fixture;
    private static java.net.URLClassLoader fixtureClasses;

    @BeforeAll static void start() throws Exception {
        if (!REAL) {
            // Only the opt-in test can see the contracts test classpath. Never package a mock in the app.
            var classes=Path.of("../devcheck-contracts/target/test-classes").toUri().toURL();
            fixtureClasses=new java.net.URLClassLoader(new java.net.URL[]{classes},WorkbenchIT.class.getClassLoader());
            try {
                var type=fixtureClasses.loadClass("edu.devcheck.contracts.FixtureServer");
                fixture=(com.sun.net.httpserver.HttpServer)type.getMethod("start",int.class).invoke(null,18080);
            } catch (java.lang.reflect.InvocationTargetException e) {
                if (!(e.getCause() instanceof java.net.BindException)) throw e;
                new Api(18080,true).projects(); // a separately launched FIXTURE must also pass the handshake
            }
        }
        Files.createDirectories(ARTIFACTS);
        Files.writeString(ARTIFACTS.resolve("actions.txt"),"");
        var started=new CompletableFuture<Void>();
        Platform.startup(()->{ Platform.setImplicitExit(false); started.complete(null); });
        started.get(20,TimeUnit.SECONDS);
    }
    @AfterAll static void finish() throws Exception {
        Platform.exit();
        if (fixture!=null) fixture.stop(0);
        if (fixtureClasses!=null) fixtureClasses.close();
    }
    private static <T> T fx(Callable<T> op) throws Exception {
        var job=new FutureTask<>(op);
        Platform.runLater(job);
        return job.get(10,TimeUnit.SECONDS);
    }
    private static Node find(String id) {
        var scene=stage.getScene();
        var control=scene.lookup("#"+id);
        if(control==null) {
            // A freshly attached TitledPane creates its content on the first CSS pass.
            scene.getRoot().applyCss();
            control=scene.lookup("#"+id);
        }
        return control;
    }
    private static String text(String id) throws Exception {
        return fx(()->((Labeled)find(id)).getText());
    }
    private static void input(String id,String value) throws Exception {
        fx(()->{ ((TextInputControl)find(id)).setText(value); return null; });
    }
    private static void select(String id,int index) throws Exception {
        fx(()->{ ((ComboBox<?>)find(id)).getSelectionModel().select(index); return null; });
    }
    private static void waitFor(Callable<Boolean> until) throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(140);
        while (!fx(until)) {
            if (System.nanoTime()>deadline) fail("UI timeout: "+text("notice"));
            Thread.sleep(35);
        }
    }
    private static void click(String id) throws Exception {
        var fired=new CompletableFuture<Void>();
        Platform.runLater(()->{
            try {
                var node=(Button)find(id);
                assertNotNull(node,id);
                assertFalse(node.isDisabled(),id);
                fired.complete(null);
                node.fire();
            } catch(Throwable t) { fired.completeExceptionally(t); }
        });
        fired.get(5,TimeUnit.SECONDS);
    }
    private static DialogPane dialog() {
        for (Window window:Window.getWindows())
            if (window.isShowing() && window.getScene().getRoot() instanceof DialogPane d) return d;
        return null;
    }
    private static void waitIdle() throws Exception {
        waitFor(()->dialog()==null && !find("nav0").isDisabled());
    }
    private static void step(String id) throws Exception {
        click(id);
        if (id.equals("generate")) waitFor(()->((Label)find("jobStatus")).getText().contains("0 / 2"));
        waitIdle();
        String note=text("notice");
        Files.writeString(ARTIFACTS.resolve("actions.txt"),"UI "+id+" => "+note+System.lineSeparator(),
                StandardOpenOption.CREATE,StandardOpenOption.APPEND);
        System.out.println("UI "+id+" => "+note);
    }
    private static void answer(boolean ok) throws Exception {
        waitFor(()->dialog()!=null || !find("nav0").isDisabled());
        assertTrue(fx(()->dialog()!=null),text("notice"));
        fx(()->{
            Button b=(Button)dialog().lookupButton(ok?ButtonType.OK:ButtonType.CANCEL);
            Platform.runLater(b::fire);
            return null;
        });
        Thread.sleep(150);
    }
    private static void shot(String name) throws Exception {
        Thread.sleep(190);
        fx(()->{
            var image=stage.getScene().snapshot(null);
            int w=(int) image.getWidth(), h=(int)image.getHeight();
            int[] pixels=new int[w*h];
            image.getPixelReader().getPixels(0,0,w,h, PixelFormat.getIntArgbInstance(),pixels,0,w);
            var frame=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            frame.setRGB(0,0,w,h,pixels,0,w);
            ImageIO.write(frame,"png",ARTIFACTS.resolve(name+".png").toFile());
            return null;
        });
    }
    private void launch(MavenRunner runner) throws Exception {
        fx(()->{
            stage=new Stage();
            app=new Workbench(runner);
            app.start(stage);
            return null;
        });
        input("directory",dir.toString());
        if (!REAL) select("service",1);
        step("connect");
        assertTrue(text("mode").contains(REAL?"REAL":"FIXTURE"),text("notice"));
    }
    private void demo() throws Exception {
        try (var paths=Files.walk(Path.of("../demo"))) {
            for (Path file:paths.filter(Files::isRegularFile).toList()) {
                Path rel=Path.of("../demo").relativize(file);
                if (!rel.startsWith("src") && !rel.toString().equals("pom.xml")) continue;
                Files.createDirectories(dir.resolve(rel).getParent());
                Files.copy(file,dir.resolve(rel));
            }
        }
    }
    @AfterEach void close() throws Exception {
        fx(()->{ if (stage!=null) stage.hide(); return null; });
    }
    @Test void modelOptionsRequireExplicitConfirmation() throws Exception {
        fx(()->{
            stage=new Stage();
            app=new Workbench();
            app.start(stage);
            ((Button)find("nav6")).fire();
            assertInstanceOf(PasswordField.class,find("modelKey"));
            assertEquals(ModelProbe.BASE,((TextField)find("modelBase")).getText());
            assertEquals(ModelProbe.DEFAULT_MODEL,((TextField)find("modelId")).getText());
            return null;
        });
        shot("model-settings");
        input("modelKey","test-fixture");
        click("modelCatalog"); answer(false); waitIdle();
        assertEquals("尚未测试",text("modelStatus"));
        click("modelTest"); answer(false); waitIdle();
        assertEquals("尚未测试",text("modelStatus"));
        input("modelBase","https://example.org/v1");
        assertTrue(fx(()->((PasswordField)find("modelKey")).getText().isEmpty()));
        input("modelKey","test-fixture");
        step("clearModelKey");
        assertTrue(fx(()->((PasswordField)find("modelKey")).getText().isEmpty()));
        step("backToProject");
    }
    @Test void workflow() throws Exception {
        launch(new MavenRunner());
        input("name","DevCheck integration");
        step("create");
        assertTrue(text("notice").contains("pom.xml"));
        demo();
        step(REAL?"create":"restore");
        if (REAL) {
            fx(()->{ ((TitledPane)find("sourceDetails")).setExpanded(true);return null; });
            input("ac","AC-PRICE-01");
            input("description","拒绝负价格");
            fx(()->{
                var files=(ListView<?>)find("sources");
                files.getSelectionModel().select(files.getItems().indexOf(SOURCE));
                return null;
            });
            step("save");
            assertEquals("AC-PRICE-01",fx(()->((TextField)find("ac")).getText()));
            input("description","价格不得为负");
            step("save");
            step("newAc");
            input("ac","AC-PRICE-01");
            input("description","重复");
            step("save");
            assertTrue(text("notice").contains("已存在"));
            select("conditions",0);
        }
        fx(()->{ ((TitledPane)find("sourceDetails")).setExpanded(true);return null; });
        shot("criteria");
        click("snapshot"); answer(true); waitIdle();
        assertFalse(text("notice").contains("HTTP"),text("notice"));
        step("nextDraft");
        if (REAL && Boolean.getBoolean("dc.draft.registered")) {
            click("nav6");
            if (Boolean.getBoolean("dc.draft.session")) {
                input("modelBase","https://api.deepseek.com");
                input("modelId","deepseek-flash");
                input("modelKey","synthetic-ui-marker");
                select("access",1);
            } else {
                select("access",2);
            }
            click("nav2");
            click("generate"); answer(false); waitIdle();
            assertFalse(Files.exists(dir.resolve(TEST)));
            click("generate"); answer(true);
            waitFor(()->((Label)find("jobStatus")).getText().contains("0 / 2"));
            assertTrue(text("draftInfo").contains("待审核"),text("notice"));
            step("reject");
            assertFalse(Files.exists(dir.resolve(TEST)));
        } else if (REAL) {
            click("nav6"); select("access",2); click("nav2");
            click("generate"); answer(true);
            waitFor(()->((Label)find("jobStatus")).getText().contains("0 / 2"));
            assertTrue(text("notice").contains("NOT_IMPLEMENTED"),text("notice"));
            shot("unavailable");
        } else {
            step("generate");
            assertTrue(fx(()->((TextArea)find("code")).getText().contains("rejectsNegative")),text("notice"));
            shot("review");
            step("reject");
            assertFalse(Files.exists(dir.resolve(TEST)));
            select("drafts",0);
            click("write"); answer(false); waitIdle();
            assertFalse(Files.exists(dir.resolve(TEST)));
            click("write"); answer(true); waitIdle();
            assertTrue(Files.readString(dir.resolve(TEST)).contains("assertThrows"));
            click("write"); answer(true); answer(false); waitIdle();
            assertTrue(text("notice").contains("取消覆盖"));
        }
        assertNull(fx(()->find("nav3")));
        if (REAL) {
            step("browseTests");
            waitFor(()->find("testLibrary").lookupAll(".check-box").stream()
                    .anyMatch(box->"demo.ZeroTest#acceptsZero".equals(box.getUserData())));
            fx(()->{((CheckBox)find("testLibrary").lookupAll(".check-box").stream()
                    .filter(box->"demo.ZeroTest#acceptsZero".equals(box.getUserData())).findFirst().orElseThrow()).fire();
                ((TitledPane)find("moreMethods")).setExpanded(true);
                return null;});
            input("reviewer","automated-demo");
            click("map"); answer(true); waitIdle();
            assertFalse(text("notice").contains("HTTP"),text("notice"));
            input("keys","demo.PriceTest#rejectsNegative");
            click("map"); answer(true); waitIdle();
            assertTrue(text("mapInfo").contains("v2"),text("notice"));
        } else {
            assertTrue(fx(()->find("methodChecks").lookupAll(".check-box").stream()
                    .anyMatch(box->"demo.PriceTest#rejectsNegative".equals(box.getUserData()))));
        }
        shot("mapping");
        step("nextRun");
        click("run"); answer(false); waitIdle();
        assertFalse(Files.exists(dir.resolve("target")));
        click("run"); answer(true);
        assertTrue(fx(()->find("cancel").isVisible()),"UI responds during Maven");
        waitIdle();
        assertTrue(text("runInfo").contains("运行结束"),text("notice"));
        shot("run");
        var result=app.lastResult();
        assertEquals(0,result.run().exitCode());
        assertEquals(REAL?1:2,result.run().reports().size());
        Files.writeString(ARTIFACTS.resolve("run.json"),Api.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(result.run()));
        Files.writeString(ARTIFACTS.resolve("stdout.txt"),result.stdout().replace(dir.toString(),"<DEMO>"));
        Files.writeString(ARTIFACTS.resolve("stderr.txt"),result.stderr().replace(dir.toString(),"<DEMO>"));
        for (var report:result.run().reports())
            Files.writeString(ARTIFACTS.resolve(Path.of(report.path()).getFileName()),report.xml());
        click("upload"); answer(true); waitIdle();
        if (REAL) {
            // DEV-005: the real backend re-evaluates the uploaded run deterministically. Mapping v2
            // requires ZeroTest#acceptsZero AND PriceTest#rejectsNegative; this REAL run only
            // produced ZeroTest, so the committed verdict is NEEDS_EVIDENCE (never a fake VERIFIED).
            assertTrue(text("notice").contains("已返回本次报告"),text("notice"));
            assertTrue(fx(()->find("results").lookupAll(".label").stream().map(v->((Label)v).getText())
                    .anyMatch(t->t.contains("缺少证据"))),text("notice"));
            shot("upload-evaluated");
            var api=new Api(8080,false);
            var list=api.projects();
            var saved=api.load(list.get(list.size()-1).path("projectId").asText());
            assertEquals(2,saved.ref("AC-PRICE-01").revision());
            assertEquals(2,saved.ref("AC-PRICE-01").mappingVersion());
            assertEquals(saved.hash(),result.run().sourceHashBefore());
            assertEquals(2,api.get(saved.base()+"/mappings/history?acId=AC-PRICE-01&revision=2").size());
            assertEquals(1,api.get(saved.base()+"/criteria/AC-PRICE-01?revision=1").path("revision").asInt());
            System.out.println("REAL revision=2, mapping=2, history=2, sourceHash matched, run evaluated deterministically");
        } else {
            int n=0;
            for (String status:List.of("VERIFIED","FAILED","NEEDS_EVIDENCE")) {
                select("scenario",n++);
                step("reports");
                assertTrue(fx(()->find("results").lookupAll(".label").stream().map(v->((Label)v).getText())
                        .anyMatch(t->t.contains("固定样例 · "+status))),text("notice"));
                shot(status);
            }
        }
    }
    void batch() throws Exception {
        step("nav1");
        for(int n=1;n<=3;n++) {
            step("newAc");
            input("description",switch(n) {
                case 1 -> "不接受负价格";
                case 2 -> "输入零时应返回一";
                default -> "超出限额时拒绝";
            });
            fx(()->{
                var list=(ListView<?>)find("sources");
                list.getSelectionModel().select(list.getItems().indexOf(SOURCE));
                return null;
            });
            step("save");
            assertEquals("AC-"+n,fx(()->((TextField)find("ac")).getText()),text("notice"));
        }
        step("nextDraft");
        fx(()->{
            for(var item:((MenuButton)find("batchCriteria")).getItems()) {
                if(item.getUserData()==null)continue;
                boolean checked=!item.getUserData().equals("AC-PRICE-01");
                ((CheckBox)((CustomMenuItem)item).getContent()).setSelected(checked);
            }
            return null;
        });
        click("generate");answer(true);
        waitFor(()->((Label)find("jobStatus")).getText().contains("0 / 2"));
        step("job-AC-3");
        assertTrue(text("notice").contains("INVALID_DRAFT"),text("notice"));
        assertEquals(3,fx(()->((ComboBox<?>)find("drafts")).getItems().size()),text("notice"));
        Set<String> methods=new HashSet<>();
        for(int n=1;n<=2;n++) {
            String id="AC-"+n;
            step("job-"+id);
            assertEquals(id,fx(()->((ComboBox<?>)find("mappingAc")).getValue()));
            assertTrue(fx(()->find("write").isDisabled()));
            step("separate");
            var key=fx(()->find("methodChecks").lookupAll(".check-box").stream()
                    .filter(c->((CheckBox)c).isSelected()).map(c->c.getUserData().toString()).findFirst().orElseThrow());
            assertTrue(methods.add(key));
            if(n==1)shot("batch-review");
            click("write"); answer(true);waitIdle();
            assertTrue(text("notice").contains("已写入"),text("notice"));
            var api=new Api(8080,false);
            var projects=api.projects();
            var state=api.load(projects.get(projects.size()-1).path("projectId").asText());
            assertEquals(key,state.mapping(id).at("/requiredTestcaseKeys/0").asText());
        }
        assertFalse(Files.exists(dir.resolve(TEST)));
        step("nextRun");
        click("run");answer(true);waitIdle();
        assertEquals(3,app.lastResult().run().reports().size());
        click("upload");answer(true);waitIdle();
        var labels=fx(()->find("results").lookupAll(".label").stream().map(v->((Label)v).getText()).toList());
        assertEquals(1,Collections.frequency(labels,"已通过"),labels.toString());
        assertEquals(1,Collections.frequency(labels,"未通过"),labels.toString());
        assertEquals(2,Collections.frequency(labels,"缺少证据"),labels.toString());
        assertTrue(labels.stream().anyMatch(t->t.contains("checkZero") && t.contains("预期为 1，实际为 0")
                && t.contains("测试位置 Price_") && !t.contains("AssertionFailureBuilder")),labels.toString());
        shot("batch-report");
        step("nav1");
        step("newAc");
        input("description","单条需求快捷入口");
        click("saveGenerate");answer(false);waitIdle();
        assertEquals("AC-4",fx(()->((ComboBox<?>)find("mappingAc")).getValue()),text("notice"));
        assertEquals(3,fx(()->((ComboBox<?>)find("drafts")).getItems().size()));
    }

    @Test void staleApprovalAndTimeout() throws Exception {
        if (REAL) {
            var api=new Api(8080,false);
            var created=api.post("/projects",Map.of("name","mapping-conflict-check"));
            String base=Api.path(created.path("projectId").asText());
            api.post(base+"/criteria",Map.of("acId","AC-EDIT","text","test","expectedRevision",0,"selectedPaths",List.of()));
            var empty=Map.of("acId","AC-EDIT","revision",1,"requiredTestcaseKeys",List.of(),"reviewer","demo");
            api.post(base+"/mappings",empty);
            var edit=Map.of("acId","AC-EDIT","revision",1,"requiredTestcaseKeys",List.of("A#test"),"reviewer","demo","mappingVersion",1);
            api.post(base+"/mappings",edit);
            var stale=new HashMap<String,Object>(edit);
            stale.put("requiredTestcaseKeys",List.of("B#other"));
            var error=assertThrows(java.io.IOException.class,()->api.post(base+"/mappings",stale));
            assertTrue(error.getMessage().contains("409"));
            System.out.println("REAL stale mapping HTTP 409");
            return;
        }
        demo();
        launch(new MavenRunner(Duration.ofMillis(250)));
        step("restore");
        step("nextDraft");
        select("draftScenario",1);
        click("generate");
        select("draftScenario",0);
        click("generate");
        waitFor(()->((TextArea)find("code")).getText().contains("rejectsNegative"));
        assertTrue(text("jobStatus").contains("1 / 2"));
        step("stopJobs");
        select("draftScenario",2);
        step("generate");
        assertTrue(text("notice").contains("MODEL_TIMEOUT"));
        select("draftScenario",0);
        step("generate");
        click("write");
        waitFor(()->dialog()!=null);
        Path file=dir.resolve(SOURCE);
        String original=Files.readString(file);
        Files.writeString(file,original+"// changed\n");
        answer(true); waitIdle();
        assertTrue(text("notice").contains("SNAPSHOT_CONFLICT"),text("notice"));
        assertFalse(Files.exists(dir.resolve(TEST)));
        Files.writeString(file,original);
        step("nav4");
        click("run"); answer(true); waitIdle();
        assertTrue(text("runInfo").contains("运行超时"),text("notice"));
        shot("timeout");
        var api=new Api(18080,true);
        var state=api.load("project-demo");
        assertThrows(java.io.IOException.class,()->api.draft(state,"AC-DEMO-01",()->false,"timeout"));
        var invalid=state.drafts().get(0).deepCopy();
        ((com.fasterxml.jackson.databind.node.ObjectNode)invalid).put("relativeTestPath","../outside.java");
        var draft=state.checkedDraft(invalid);
        assertThrows(java.io.IOException.class,()->new Review(new Workspace(dir),Review.Action.WRITE,state.context(),draft));
        step("nav2");
        fx(()->{ app.displayDraft(invalid); return null; });
        step("write");
        assertTrue(text("notice").contains("PATH_OUTSIDE_PROJECT"));
        assertFalse(Files.exists(dir.resolve(TEST)));
    }

    private static void changeIdle() throws Exception {
        waitFor(()->find("loadChanges")!=null && !find("loadChanges").isDisabled());
    }
    private static void change(String id) throws Exception {
        click(id);
        changeIdle();
        System.out.println("change "+id+" => "+text("changeStatus"));
    }
    private static void branch(String name) throws Exception {
        fx(()->{ ((ComboBox<?>)find("branch")).getEditor().setText(name); return null; });
    }
    private static int count(String id) throws Exception {
        return fx(()->((ListView<?>)find(id)).getItems().size());
    }
    private static void requireWidth(String... ids) throws Exception {
        for (String id:ids) fx(()->{
            var node=find(id);
            var bounds=node.localToScene(node.getBoundsInLocal());
            assertTrue(bounds.getMinX()>=0 && bounds.getMaxX()<=stage.getScene().getWidth(),id+" "+bounds);
            if (id.startsWith("nav")) assertTrue(bounds.getMaxY()<=stage.getScene().getHeight(),id);
            return null;
        });
    }
    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(named="dc.real",matches="true")
    @Test void changeWorkbench() throws Exception {
        var built=GitFixtureBuilder.buildMultiLayerRepo(dir);
        launch(new MavenRunner());
        input("directory",built.repoRoot().toString());
        step("restore");
        assertTrue(fx(()->find("conditions")!=null),text("notice"));
        fx(()->{ stage.setWidth(980); stage.setHeight(650); return null; });
        step("nav7");
        changeIdle();
        assertTrue(fx(()->((ComboBox<?>)find("branch")).getItems().contains("main")),text("changeStatus"));
        requireWidth("nav6","nav7","branch","compare","analyze","loadChanges");
        branch("missing-branch");
        change("compare");
        assertTrue(text("changeStatus").contains("INVALID_INPUT"),text("changeStatus"));
        branch(built.baselineCommitSha());
        assertTrue(fx(()->find("changeCriteria")==null && find("criterionReviews")==null));
        change("retryChange");
        assertTrue(fx(()->find("changeHashes")!=null),text("changeStatus"));
        assertTrue(text("changeHashes").contains(built.baselineCommitSha()));
        assertFalse(text("changeHashes").contains("AC-DEMO-01"));
        assertTrue(fx(()->find("criterionReviews")==null));
        assertEquals(11,count("facts"));
        assertEquals(4,count("impacts"));
        assertEquals(0,count("checks"));
        shot("git-minimum");
        fx(()->{ stage.setWidth(1220); stage.setHeight(930); return null; });
        change("analyze");
        assertTrue(text("changeStatus").contains("report-gitSuccess"),text("changeStatus"));
        assertEquals(1,count("checks"));
        assertTrue(text("changeVersion").contains("过期"));
        assertTrue(text("mode").contains("FIXTURE") && text("mode").contains("127.0.0.1:18080"));
        shot("git-success");
        // Change a real file. History must still show the archived L3 import and original snapshot.
        Path changed=built.repoRoot().resolve("src/main/java/demo/order/CouponCheckout.java");
        Files.writeString(changed,"// CURRENT FILE CHANGED\n");
        step("nav1");
        step("nav7");
        changeIdle();
        assertTrue(text("changeVersion").contains("工作区已变更"),text("changeVersion"));
        change("loadChanges");
        assertTrue(text("changeVersion").contains("工作区已变更"),text("changeVersion"));
        assertEquals(1,count("checks"));
        shot("git-stale");
        fx(()->{
            var link=(Hyperlink)find("checks").lookupAll(".citation").stream()
                    .filter(node->((Hyperlink)node).getText().contains("CouponCheckout.java")).findFirst().orElseThrow();
            assertNotNull(link);
            Platform.runLater(link::fire);
            return null;
        });
        waitFor(()->dialog()!=null);
        fx(()->{
            var pane=dialog();
            assertTrue(pane.getHeaderText().contains("L"));
            String archived=((TextArea)pane.lookup("#sourceSnippet")).getText();
            assertTrue(archived.contains("LegacyCoupon") && archived.startsWith("3   "),archived);
            assertFalse(archived.contains("CURRENT FILE CHANGED"));
            ((Button)pane.lookupButton(ButtonType.CLOSE)).fire();
            return null;
        });
        for (int i=1;i<=3;i++) {
            select("changeSample",i);
            change("loadChanges");
            String tag=List.of("","gitEmpty","gitDegraded","gitLegacy").get(i);
            assertTrue(text("changeStatus").contains(tag),text("changeStatus"));
            assertEquals(0,count("checks"));
            assertEquals(i==1?0:11,count("facts"));
            if (i==1) assertTrue(text("changeStatus").contains("无净变化"));
            if (i==2) assertTrue(text("changeStatus").contains("降级"));
            if (i==3) {
                assertTrue(text("changeVersion").contains("旧版"));
                waitFor(()->find("impacts").lookup(".missingSource")!=null);
            }
            shot(tag);
        }
        select("changeSample",4);
        change("analyze");
        assertTrue(text("changeStatus").contains("MODEL_TIMEOUT"),text("changeStatus"));
        shot("git-timeout");
        select("changeSample",5);
        click("retryChange");
        waitFor(()->find("cancelChange").isVisible());
        assertFalse(fx(()->find("nav0").isDisabled()));
        click("cancelChange");
        changeIdle();
        assertTrue(text("changeStatus").contains("取消"));
        assertEquals(built.baselineCommitSha(),fx(()->((ComboBox<?>)find("branch")).getEditor().getText()));
        select("changeSample",0);
        change("retryChange");
        assertEquals(1,count("checks"));
        select("changeSample",6);
        change("loadChanges");
        assertEquals(2,fx(()->((ComboBox<?>)find("changeHistory")).getItems().size()),text("changeStatus"));
        select("changeHistory",1);
        changeIdle();
        assertTrue(fx(()->find("changeVersion")!=null),text("changeStatus"));
        // A completed request precedes the JavaFX pulse which populates virtualized cells.
        waitFor(()->stage.getScene().getRoot().lookupAll(".citation").stream()
                .anyMatch(x->((Hyperlink)x).getText().contains("侧别未知")));
    }

    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(named="dc.real",matches="true")
    @Test void externalTargetAndLateProjectResponse() throws Exception {
        demo();
        // Test-only loopback HTTP peer. No model, session key, Docker or database.
        var peer=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        String target="127.0.0.1:"+peer.getAddress().getPort();
        var mode=new java.util.concurrent.atomic.AtomicReference<>("FIXTURE");
        var slow=new CountDownLatch(1);
        var release=new CountDownLatch(1);
        var sent=new CountDownLatch(1);
        var order=new CopyOnWriteArrayList<String>();
        var exposed=new java.util.concurrent.atomic.AtomicBoolean();
        var executor=Executors.newVirtualThreadPerTaskExecutor();
        peer.setExecutor(executor);
        peer.createContext("/api/",e->{
            try (e) {
                if (e.getRequestHeaders().containsKey("X-DevCheck-Model-Key")
                        || e.getRequestHeaders().containsKey("X-DevCheck-Fixture")) exposed.set(true);
                var path=e.getRequestURI().getPath();
                boolean a=path.startsWith("/api/projects/A");
                String id=a?"A":"B";
                Object data=List.of();
                if (path.endsWith("/ready")) data=Map.of("status","UP","mode",mode.get());
                if (path.endsWith("/projects")) data=List.of(Map.of("projectId","A","name","A"),Map.of("projectId","B","name","B"));
                if (path.endsWith("/"+id)) data=Map.of("project",Map.of("name",id),"criteria",
                        a?List.of(Map.of("acId","AC-A","revision",1,"text","first project")):List.of());
                if (a && path.endsWith("/drafts")) data=List.of(Map.of("draftId","d","code","first","acId","AC-A","revision",1));
                if (a && path.endsWith("/mappings")) data=List.of(Map.of("acId","AC-A","revision",1,
                        "requiredTestcaseKeys",List.of("Old#method"),"mappingVersion",1));
                boolean report=path.endsWith("/change-reports");
                if (report) {
                    if (a) {
                        slow.countDown();
                        try { release.await(30,TimeUnit.SECONDS); }
                        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
                    }
                    data=List.of(Map.of("reportId","broken"),Map.of("reportId","report-"+id,"baselineCommitSha","a".repeat(40),
                            "workingTreeSnapshotId","tree-"+id,"changes",List.of(),"impacts",List.of(),"suggestedChecks",List.of()));
                    order.add(id);
                }
                byte[] bytes=Api.JSON.writeValueAsBytes(data);
                e.getResponseHeaders().set("X-DevCheck-Mode",mode.get());
                e.sendResponseHeaders(200,bytes.length);
                e.getResponseBody().write(bytes);
                if (report && a) sent.countDown();
            }
        });
        peer.start();
        try {
            fx(()->{ stage=new Stage(); app=new Workbench(); app.start(stage);
                stage.setWidth(980); stage.setHeight(650); return null; });
            input("directory",dir.toString());
            input("backendUrl","http://"+target);
            step("connect");
            assertTrue(text("notice").contains("模式"),text("notice"));
            assertTrue(text("mode").contains(target));
            mode.set("REAL");
            step("connect");
            assertTrue(text("mode").contains("REAL") && text("mode").contains(target));
            requireWidth("connect","restore","create","backendUrl");
            step("restore");
            step("nav2");
            assertEquals(1,fx(()->((ComboBox<?>)find("drafts")).getItems().size()),text("notice"));
            select("drafts",0);
            assertEquals("first",fx(()->((TextArea)find("code")).getText()));
            assertTrue(fx(()->find("methodChecks").lookupAll(".check-box").stream()
                    .anyMatch(box->"Old#method".equals(box.getUserData()))));
            fx(()->{((TitledPane)find("moreMethods")).setExpanded(true);return null;});
            input("reviewer","A-reviewer");
            step("nav7");
            assertFalse(fx(()->find("changeSample").isVisible()));
            click("loadChanges");
            assertTrue(slow.await(8,TimeUnit.SECONDS));
            step("nav0"); select("existing",1); step("restore");
            assertTrue(fx(()->((TextField)find("ac")).getText().isEmpty()));
            step("nav2");
            assertTrue(fx(()->((TextArea)find("code")).getText().isEmpty()
                    && ((ComboBox<?>)find("drafts")).getItems().isEmpty()));
            fx(()->{((TitledPane)find("moreMethods")).setExpanded(true);return null;});
            assertTrue(fx(()->find("methodChecks").lookupAll(".check-box").isEmpty()));
            assertTrue(fx(()->((TextField)find("reviewer")).getText().isEmpty()
                    && ((TextArea)find("keys")).getText().isEmpty()));
            step("nav7");
            change("loadChanges");
            assertTrue(text("changeStatus").contains("report-B"),text("changeStatus"));
            release.countDown();
            assertTrue(sent.await(8,TimeUnit.SECONDS));
            Thread.sleep(350);
            assertEquals(List.of("B","A"),order);
            assertTrue(text("changeStatus").contains("report-B"));
            assertTrue(text("changeHashes").contains("tree-B"));
            assertTrue(text("changeStatus").contains("已跳过 1 份"),text("changeStatus"));
            assertEquals(1,fx(()->((ComboBox<?>)find("changeHistory")).getItems().size()));
            System.out.println("HTTP test peer order B,A / final report-B / project A state cleared");
            step("nav6"); input("modelKey","synthetic"); step("nav0"); select("service",1);
            step("nav6"); assertTrue(fx(()->((PasswordField)find("modelKey")).getText().isEmpty()));
            step("nav0"); step("nav7");
            assertTrue(text("notice").contains("先创建"));
            select("service",0);
        } finally { release.countDown(); peer.stop(0); executor.close(); }
        step("connect");
        assertTrue(text("mode").contains(target) && text("mode").contains("未连接"));
        assertTrue(text("notice").contains("不可用"),text("notice"));
        assertEquals("http://"+target,fx(()->((TextField)find("backendUrl")).getText()));
        assertFalse(exposed.get());
    }

    @org.junit.jupiter.api.condition.DisabledIfSystemProperty(named="dc.real",matches="true")
    @Test void externalChangeSubmissionRequiresFreshApproval() throws Exception {
        // Exercise the production UI route against an isolated HTTP peer, without a provider or key.
        var repo=GitFixtureBuilder.buildCleanBaselineRepo(dir);
        String pathName="src/main/java/demo/pricing/PriceService.java";
        Path price=repo.repoRoot().resolve(pathName);
        Files.writeString(price,Files.readString(price).replace("discountCents < 0)",
                "discountCents < 0 || discountCents > 5000)"));
        var peer=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        var sent=new CopyOnWriteArrayList<com.fasterxml.jackson.databind.JsonNode>();
        var revision=new java.util.concurrent.atomic.AtomicInteger(1);
        var unexpected=new CopyOnWriteArrayList<String>();
        peer.createContext("/api/",e->{
            try (e) {
                var headers=e.getRequestHeaders();
                String path=e.getRequestURI().getPath();
                boolean post=path.equals("/api/projects/p/change-jobs");
                if (headers.containsKey("X-DevCheck-Model-Key") || headers.containsKey("X-DevCheck-Fixture")
                        || !Objects.equals(post?"backend":null,headers.getFirst("X-DevCheck-Model-Mode")))
                    unexpected.add(path);
                Object response=switch (path) {
                    case "/api/health/ready" -> Map.of("status","UP","mode","REAL");
                    case "/api/projects" -> List.of(Map.of("projectId","p","name","Synthetic"));
                    case "/api/projects/p" -> Map.of("project",Map.of("projectId","p","name","Synthetic"),
                            "criteria",List.of(Map.of("acId","AC-1","revision",revision.get(),"text","折扣超过 5000 分时应拒绝","selectedPaths",List.of(pathName))));
                    case "/api/projects/p/change-jobs" -> {
                        sent.add(Api.JSON.readTree(e.getRequestBody()));
                        yield Map.of("jobId","j","kind","CHANGE","status","QUEUED");
                    }
                    case "/api/jobs/j" -> {
                        com.fasterxml.jackson.databind.node.ObjectNode report=sent.getFirst().deepCopy();
                        report.remove("idempotencyKey");
                        report.put("reportId","verified-binding").put("suggestionStatus","UNAVAILABLE")
                                .put("suggestionReason","Synthetic timeout").putArray("suggestedChecks");
                        if (sent.size()==2) {
                            report.put("suggestionStatus","AVAILABLE").remove("suggestionReason");
                            var item=report.withArray("suggestedChecks").addObject()
                                    .put("text","复测折扣上限和相邻金额。").put("reason","优惠订单金额可能受影响。");
                            item.putArray("possibleImpactIds");
                            var ids=item.putArray("changeIds");
                            var refs=item.putArray("sourceRefs");
                            var descriptions=item.putObject("overview").put("architecture","没有观察到组件职责变化。")
                                    .putArray("functionality");
                            for (var fact:report.path("changes")) if (ChangeReport.active(fact)) {
                                ids.add(fact.path("changeId"));
                                fact.path("sourceRefs").forEach(refs::add);
                                descriptions.add("折扣金额增加了上限。");
                            }
                        }
                        yield Map.of("jobId","j","kind","CHANGE","status","SUCCEEDED","changeReport",report);
                    }
                    default -> List.of();
                };
                byte[] bytes=Api.JSON.writeValueAsBytes(response);
                e.getResponseHeaders().set("X-DevCheck-Mode","REAL");
                e.sendResponseHeaders(post?202:200,bytes.length);
                e.getResponseBody().write(bytes);
            }
        });
        peer.start();
        try {
            fx(()->{ stage=new Stage(); app=new Workbench(); app.start(stage); return null; });
            input("backendUrl","http://127.0.0.1:"+peer.getAddress().getPort());
            input("directory",repo.repoRoot().toString());
            step("connect"); step("restore"); step("nav6"); select("access",2); step("nav7");
            changeIdle();
            branch("main");
            change("compare");
            assertFalse(fx(()->find("analyze").isDisabled()),text("changeStatus"));
            assertTrue(fx(()->find("changeCriteria")==null && find("criterionReviews")==null));
            assertTrue(count("facts")>0);
            assertEquals(0,count("checks"));
            shot("git-review");
            click("analyze"); answer(true); answer(false);
            assertTrue(text("changeStatus").contains("取消"),text("changeStatus"));
            assertTrue(sent.isEmpty());
            click("analyze"); answer(true);
            var original=Files.readString(price);
            Files.writeString(price,original+"\n// changed after preview\n");
            answer(true); changeIdle();
            assertTrue(text("changeStatus").contains("过期"),text("changeStatus"));
            assertTrue(sent.isEmpty());
            Files.writeString(price,original);
            revision.set(2); // A project AC edit must not invalidate an independent Git comparison.
            click("retryChange"); answer(true); answer(true); changeIdle();
            assertEquals(1,sent.size(),text("changeStatus"));
            var request=sent.getFirst();
            assertEquals(repo.baselineCommitSha(),request.path("baselineCommitSha").asText());
            assertEquals(Api.JSON.createArrayNode(),request.path("criteria"));
            assertTrue(text("changeStatus").contains("已降级"),text("changeStatus"));
            assertTrue(text("changeVersion").contains("版本一致"));
            assertTrue(count("facts")>0);
            assertEquals(0,count("checks"));
            assertTrue(unexpected.isEmpty(),unexpected.toString());
            System.out.println("External HTTP peer: cancelled=0, stale=0, approved=1 POST; archived facts retained");
            change("compare");
            click("analyze"); answer(true); answer(false);
            assertEquals(1,sent.size(),"Declining another model call must not post a job");
            click("analyze"); answer(true); answer(true); changeIdle();
            assertEquals(2,sent.size());
            assertNotEquals(request.get("idempotencyKey"),sent.getLast().get("idempotencyKey"));
            assertEquals(request.get("workingTreeSnapshotId"),sent.getLast().get("workingTreeSnapshotId"));
            assertTrue(unexpected.isEmpty(),unexpected.toString());
            assertEquals(1,count("checks"),text("changeStatus"));
            waitFor(()->find("checks").lookupAll(".label").stream().map(n->((Label)n).getText()).toList()
                    .containsAll(List.of("功能变化","架构变化","潜在影响","验证建议","复测折扣上限和相邻金额。")));
            shot("git-overview");
            System.out.println("New comparison after degradation: fresh key, fresh consent, unchanged workspace");
        } finally { peer.stop(0); }
    }
}
