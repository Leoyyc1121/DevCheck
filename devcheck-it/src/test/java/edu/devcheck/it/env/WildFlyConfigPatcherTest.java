package edu.devcheck.it.env;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WildFlyConfigPatcherTest {

    @Test
    void patchesStandaloneXmlToPostgresWithoutEmbeddingPlaintextSecrets(@TempDir Path tempDir) throws Exception {
        String sampleXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <server xmlns="urn:jboss:domain:20.0">
                    <profile>
                        <subsystem xmlns="urn:jboss:domain:datasources:7.2">
                            <datasources>
                                <datasource jndi-name="java:jboss/datasources/ExampleDS" pool-name="ExampleDS" enabled="true" use-java-context="true">
                                    <connection-url>jdbc:h2:mem:test</connection-url>
                                    <driver>h2</driver>
                                    <security user-name="sa" password="sa"/>
                                </datasource>
                                <drivers>
                                    <driver name="h2" module="com.h2database.h2">
                                        <xa-datasource-class>org.h2.jdbcx.JdbcDataSource</xa-datasource-class>
                                    </driver>
                                </drivers>
                            </datasources>
                        </subsystem>
                        <subsystem xmlns="urn:jboss:domain:ee:6.0">
                            <default-bindings datasource="java:jboss/datasources/ExampleDS"/>
                        </subsystem>
                    </profile>
                    <socket-binding-group name="standard-sockets" default-interface="public">
                        <socket-binding name="http" port="${jboss.http.port:8080}"/>
                        <socket-binding name="txn-recovery-environment" port="4712"/>
                        <socket-binding name="txn-status-manager" port="4713"/>
                    </socket-binding-group>
                </server>
                """;
        Path src = tempDir.resolve("source-standalone.xml");
        Path dst = tempDir.resolve("patched-standalone.xml");
        Files.writeString(src, sampleXml, StandardCharsets.UTF_8);

        WildFlyConfigPatcher.patchStandaloneXml(src, dst);

        String patched = Files.readString(dst, StandardCharsets.UTF_8);
        assertFalse(patched.contains("ExampleDS"), "In-memory H2 ExampleDS must be removed");
        assertFalse(patched.contains("jdbc:h2:mem"), "No H2 memory JDBC URL may remain");
        assertTrue(patched.contains("jndi-name=\"java:jboss/datasources/DevCheckDS\""),
                "DevCheckDS JNDI binding must be configured");
        assertTrue(patched.contains("${env.DEV_CHECK_DB_URL:jdbc:postgresql://127.0.0.1:55432/devcheck}"),
                "PostgreSQL JDBC URL expression must be configured");
        assertTrue(patched.contains("password=\"${env.DEV_CHECK_DB_PASSWORD}\""),
                "Password must use env placeholder rather than plaintext");
        assertTrue(patched.contains("datasource=\"java:jboss/datasources/DevCheckDS\""),
                "EE default-bindings must point to DevCheckDS");
        assertTrue(patched.contains("${jboss.txn.recovery.port:14712}"),
                "Transaction recovery socket binding must be parameterized");
    }

    @Test
    void installsPostgresModuleDescriptor(@TempDir Path tempDir) throws Exception {
        Path fakeDriver = tempDir.resolve("postgresql-stub.jar");
        Files.writeString(fakeDriver, "stub-jar-bytes", StandardCharsets.UTF_8);
        Path modulesDir = tempDir.resolve("modules");

        WildFlyConfigPatcher.installPostgresModule(fakeDriver, modulesDir);

        Path moduleXml = modulesDir.resolve("org/postgresql/main/module.xml");
        Path copiedJar = modulesDir.resolve("org/postgresql/main/postgresql.jar");
        assertTrue(Files.isRegularFile(moduleXml));
        assertTrue(Files.isRegularFile(copiedJar));
        String descriptor = Files.readString(moduleXml, StandardCharsets.UTF_8);
        assertTrue(descriptor.contains("module name=\"org.postgresql\""));
        assertTrue(descriptor.contains("resource-root path=\"postgresql.jar\""));
    }
}
