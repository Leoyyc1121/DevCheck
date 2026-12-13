package edu.devcheck.desktop;

public final class Launcher {
    public static void main(String[] args) throws java.io.IOException {
        if (Boolean.getBoolean("dc.prepare")) {
            // Record only the resolved runtime paths. The launcher supplies a fresh session after Maven exits.
            java.nio.file.Files.write(java.nio.file.Path.of("target", "desktop-launch.txt"),
                    java.util.List.of(System.getProperty("dc.maven.home"), System.getProperty("java.class.path")));
            return;
        }
        javafx.application.Application.launch(Workbench.class, args);
    }
}
