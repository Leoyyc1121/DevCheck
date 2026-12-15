import edu.devcheck.it.env.WildFlyConfigPatcher;
import java.nio.file.Files;
import java.nio.file.Path;

/** Provision the same datasource and WAR as the standalone integration harness. */
public class Provision {
    public static void main(String[] args) throws Exception {
        Path target = Path.of("devcheck-it/target");
        Path home = Path.of("/opt/wildfly");
        Path base = Path.of("/opt/base");
        WildFlyConfigPatcher.provisionRuntimeBase(home, target.resolve("drivers/postgresql.jar"), base);
        var deployments = base.resolve("standalone/deployments");
        Files.copy(target.resolve("deployments/ROOT.war"), deployments.resolve("ROOT.war"));
        Files.createFile(deployments.resolve("ROOT.war.dodeploy"));
    }
}
