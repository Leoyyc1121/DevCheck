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

    @BeforeAll static void start() throws Exception {
        Files.createDirectories(ARTIFACTS);
        Files.writeString(ARTIFACTS.resolve("actions.txt"),"");
        var started=new CompletableFuture<Void>();
        Platform.startup(()->{ Platform.setImplicitExit(false); started.complete(null); });
        started.get(20,TimeUnit.SECONDS);
    }
    @AfterAll static void finish() { Platform.exit(); }
    private static <T> T fx(Callable<T> op) throws Exception {
        var job=new FutureTask<>(op);
        Platform.runLater(job);
        return job.get(10,TimeUnit.SECONDS);
    }
    private static Node find(String id) { return stage.getScene().lookup("#"+id); }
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
            assertTrue(text("draftInfo").contains("REVIEW_REQUIRED"),text("notice"));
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
        step("nextMapping");
        input("reviewer","automated-demo");
        input("keys",REAL?"demo.ZeroTest#acceptsZero":"demo.PriceTest#rejectsNegative");
        click("map"); answer(true); waitIdle();
        assertFalse(text("notice").contains("HTTP"),text("notice"));
        if (REAL) {
            input("keys","demo.ZeroTest#acceptsZero\ndemo.PriceTest#rejectsNegative");
            click("map"); answer(true); waitIdle();
            assertTrue(text("mapInfo").contains("v2"),text("notice"));
        }
        shot("mapping");
        step("nextRun");
        click("run"); answer(false); waitIdle();
        assertFalse(Files.exists(dir.resolve("target")));
        click("run"); answer(true);
        assertTrue(fx(()->find("cancel").isVisible()),"UI responds during Maven");
        waitIdle();
        assertTrue(text("runInfo").contains("FINISHED"),text("notice"));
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
                    .anyMatch(t->t.contains("NEEDS_EVIDENCE"))),text("notice"));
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
        assertTrue(text("runInfo").contains("TIMEOUT"),text("notice"));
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
}
