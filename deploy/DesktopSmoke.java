import edu.devcheck.desktop.Workbench;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.stage.Stage;
import java.net.URI;
import java.util.concurrent.*;

/** Read the actual JavaFX controls, including the server-generated ID, then close only this stage. */
public class DesktopSmoke {
    static Stage stage;
    static Workbench app;

    static <T> T fx(Callable<T> check) throws Exception {
        var task = new FutureTask<>(check);
        Platform.runLater(task);
        return task.get(15, TimeUnit.SECONDS);
    }

    static void await(Callable<Boolean> check) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(45);
        while (!fx(check)) {
            if (System.nanoTime() > deadline) throw new AssertionError("Unexpected desktop state");
            Thread.sleep(100);
        }
    }

    public static void main(String[] args) throws Exception {
        String endpoint = URI.create(System.getenv("DEV_CHECK_BACKEND_URL")).getAuthority();
        Platform.startup(() -> Platform.setImplicitExit(false));
        try {
            fx(() -> {
                app = new Workbench();
                stage = new Stage();
                app.start(stage);
                return null;
            });
            await(() -> {
                var root = stage.getScene().getRoot();
                String mode = ((Label)root.lookup("#mode")).getText();
                var list = (ComboBox<?>)root.lookup("#existing");
                return mode.contains("REAL") && mode.contains(endpoint)
                        && list.getItems().stream().anyMatch(x -> x.toString().endsWith(" /   " + args[0]));
            });
            System.out.println("JavaFX REAL " + endpoint + " read " + args[0]);
            // An unavailable endpoint must not silently fall back to the server on 8080.
            fx(() -> {
                var root = stage.getScene().getRoot();
                ((TextField)root.lookup("#backendUrl")).setText("http://127.0.0.1:1");
                ((Button)root.lookup("#connect")).fire();
                return null;
            });
            await(() -> {
                var root = stage.getScene().getRoot();
                var connect = (Button)root.lookup("#connect");
                return !connect.isDisabled() && connect.getText().contains("重试")
                        && ((Label)root.lookup("#mode")).getText().contains("未连接");
            });
            System.out.println("Unavailable backend: disconnected, retry enabled");
        } finally {
            fx(() -> { stage.close(); app.stop(); return null; });
            Platform.exit();
        }
    }
}
