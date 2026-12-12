package edu.devcheck.it.env;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Provisions an isolated WildFly 35 runtime base directory with the PostgreSQL JDBC module
 * and patches standalone.xml to bind DevCheckDS (and EE default-bindings) to PostgreSQL 16
 * using environment placeholders (never persisting database passwords to disk).
 */
public final class WildFlyConfigPatcher {
    public static final String DATASOURCE_JNDI = "java:jboss/datasources/DevCheckDS";
    public static final String DATASOURCE_POOL = "DevCheckDS";
    public static final String POSTGRES_MODULE_NAME = "org.postgresql";

    private static final String[] CONFIG_FILES_TO_COPY = {
            "logging.properties",
            "application-users.properties",
            "application-roles.properties",
            "mgmt-users.properties",
            "mgmt-groups.properties"
    };

    private WildFlyConfigPatcher() {
    }

    public static void provisionRuntimeBase(Path wildflyDistDir, Path driverJar, Path runtimeDir) throws Exception {
        installPostgresModule(driverJar, runtimeDir.resolve("modules"));

        Path srcConfigDir = wildflyDistDir.resolve("standalone").resolve("configuration");
        Path dstBaseDir = runtimeDir.resolve("standalone");
        Path dstConfigDir = dstBaseDir.resolve("configuration");
        Files.createDirectories(dstConfigDir);
        Files.createDirectories(dstBaseDir.resolve("deployments"));
        Files.createDirectories(dstBaseDir.resolve("log"));
        Files.createDirectories(dstBaseDir.resolve("data"));
        Files.createDirectories(dstBaseDir.resolve("tmp"));

        for (String fileName : CONFIG_FILES_TO_COPY) {
            Path src = srcConfigDir.resolve(fileName);
            if (Files.isRegularFile(src)) {
                Files.copy(src, dstConfigDir.resolve(fileName), StandardCopyOption.REPLACE_EXISTING);
            }
        }

        patchStandaloneXml(srcConfigDir.resolve("standalone.xml"), dstConfigDir.resolve("standalone.xml"));
    }

    public static void installPostgresModule(Path driverJar, Path modulesRoot) throws IOException {
        if (!Files.isRegularFile(driverJar)) {
            throw new IllegalStateException("PostgreSQL JDBC driver JAR not found at: " + driverJar);
        }
        Path moduleMainDir = modulesRoot.resolve("org" + File.separator + "postgresql" + File.separator + "main");
        Files.createDirectories(moduleMainDir);
        Files.copy(driverJar, moduleMainDir.resolve("postgresql.jar"), StandardCopyOption.REPLACE_EXISTING);

        String moduleXml = """
                <?xml version="1.0" encoding="UTF-8"?>
                <module name="org.postgresql" xmlns="urn:jboss:module:1.9">
                    <resources>
                        <resource-root path="postgresql.jar"/>
                    </resources>
                    <dependencies>
                        <module name="java.base"/>
                        <module name="java.logging"/>
                        <module name="java.management"/>
                        <module name="java.naming"/>
                        <module name="java.security.jgss"/>
                        <module name="java.sql"/>
                        <module name="java.transaction.xa"/>
                        <module name="java.xml"/>
                    </dependencies>
                </module>
                """;
        Files.writeString(moduleMainDir.resolve("module.xml"), moduleXml, StandardCharsets.UTF_8);
    }

    public static void patchStandaloneXml(Path sourceXml, Path targetXml) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setNamespaceAware(true);
        dbf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        dbf.setFeature("http://xml.org/sax/features/external-general-entities", false);
        dbf.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        DocumentBuilder builder = dbf.newDocumentBuilder();

        Document doc;
        try (InputStream in = Files.newInputStream(sourceXml)) {
            doc = builder.parse(in);
        }

        patchDatasourcesSubsystem(doc);
        patchEeDefaultBindings(doc);
        patchTxnSocketBindings(doc);

        Files.createDirectories(targetXml.getParent());
        TransformerFactory tf = TransformerFactory.newInstance();
        tf.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        Transformer transformer = tf.newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        transformer.setOutputProperty(OutputKeys.INDENT, "yes");
        try (OutputStream out = Files.newOutputStream(targetXml)) {
            transformer.transform(new DOMSource(doc), new StreamResult(out));
        }
    }

    private static void patchDatasourcesSubsystem(Document doc) {
        Element datasourcesEl = findFirstByLocalName(doc.getDocumentElement(), "datasources");
        if (datasourcesEl == null) {
            throw new IllegalStateException("Missing <datasources> element in standalone.xml");
        }
        String ns = datasourcesEl.getNamespaceURI();

        List<Node> toRemove = new ArrayList<>();
        NodeList children = datasourcesEl.getChildNodes();
        Element driversEl = null;
        for (int i = 0; i < children.getLength(); i++) {
            Node child = children.item(i);
            if (child instanceof Element el) {
                String local = localName(el);
                if ("datasource".equals(local)) {
                    String poolName = el.getAttribute("pool-name");
                    String jndiName = el.getAttribute("jndi-name");
                    if ("ExampleDS".equals(poolName)
                            || DATASOURCE_POOL.equals(poolName)
                            || DATASOURCE_JNDI.equals(jndiName)) {
                        toRemove.add(el);
                    }
                } else if ("drivers".equals(local)) {
                    driversEl = el;
                }
            }
        }
        for (Node node : toRemove) {
            datasourcesEl.removeChild(node);
        }

        Element dsEl = createElement(doc, ns, "datasource");
        dsEl.setAttribute("jndi-name", DATASOURCE_JNDI);
        dsEl.setAttribute("pool-name", DATASOURCE_POOL);
        dsEl.setAttribute("enabled", "true");
        dsEl.setAttribute("use-java-context", "true");

        Element connUrl = createElement(doc, ns, "connection-url");
        connUrl.setTextContent("${env.DEV_CHECK_DB_URL:jdbc:postgresql://127.0.0.1:55432/devcheck}");
        dsEl.appendChild(connUrl);

        Element driverRef = createElement(doc, ns, "driver");
        driverRef.setTextContent("postgresql");
        dsEl.appendChild(driverRef);

        Element poolEl = createElement(doc, ns, "pool");
        Element minPool = createElement(doc, ns, "min-pool-size");
        minPool.setTextContent("0");
        Element maxPool = createElement(doc, ns, "max-pool-size");
        maxPool.setTextContent("16");
        poolEl.appendChild(minPool);
        poolEl.appendChild(maxPool);
        dsEl.appendChild(poolEl);

        Element securityEl = createElement(doc, ns, "security");
        securityEl.setAttribute("user-name", "${env.DEV_CHECK_DB_USER:devcheck}");
        securityEl.setAttribute("password", "${env.DEV_CHECK_DB_PASSWORD}");
        dsEl.appendChild(securityEl);

        Element validationEl = createElement(doc, ns, "validation");
        Element checkerEl = createElement(doc, ns, "valid-connection-checker");
        checkerEl.setAttribute("class-name",
                "org.jboss.jca.adapters.jdbc.extensions.postgres.PostgreSQLValidConnectionChecker");
        Element validateOnMatch = createElement(doc, ns, "validate-on-match");
        validateOnMatch.setTextContent("true");
        Element bgValidation = createElement(doc, ns, "background-validation");
        bgValidation.setTextContent("false");
        Element sorterEl = createElement(doc, ns, "exception-sorter");
        sorterEl.setAttribute("class-name",
                "org.jboss.jca.adapters.jdbc.extensions.postgres.PostgreSQLExceptionSorter");
        validationEl.appendChild(checkerEl);
        validationEl.appendChild(validateOnMatch);
        validationEl.appendChild(bgValidation);
        validationEl.appendChild(sorterEl);
        dsEl.appendChild(validationEl);

        if (driversEl != null) {
            datasourcesEl.insertBefore(dsEl, driversEl);
        } else {
            datasourcesEl.appendChild(dsEl);
            driversEl = createElement(doc, ns, "drivers");
            datasourcesEl.appendChild(driversEl);
        }

        List<Node> driversToRemove = new ArrayList<>();
        NodeList driverNodes = driversEl.getChildNodes();
        for (int i = 0; i < driverNodes.getLength(); i++) {
            Node node = driverNodes.item(i);
            if (node instanceof Element el && "driver".equals(localName(el))) {
                String name = el.getAttribute("name");
                if ("postgresql".equals(name) || "h2".equals(name)) {
                    driversToRemove.add(el);
                }
            }
        }
        for (Node node : driversToRemove) {
            driversEl.removeChild(node);
        }

        Element pgDriver = createElement(doc, ns, "driver");
        pgDriver.setAttribute("name", "postgresql");
        pgDriver.setAttribute("module", POSTGRES_MODULE_NAME);
        Element driverClass = createElement(doc, ns, "driver-class");
        driverClass.setTextContent("org.postgresql.Driver");
        Element xaClass = createElement(doc, ns, "xa-datasource-class");
        xaClass.setTextContent("org.postgresql.xa.PGXADataSource");
        pgDriver.appendChild(driverClass);
        pgDriver.appendChild(xaClass);
        driversEl.appendChild(pgDriver);
    }

    private static void patchEeDefaultBindings(Document doc) {
        Element defaultBindings = findFirstByLocalName(doc.getDocumentElement(), "default-bindings");
        if (defaultBindings == null) {
            throw new IllegalStateException("Missing <default-bindings> element in standalone.xml");
        }
        defaultBindings.setAttribute("datasource", DATASOURCE_JNDI);
    }

    private static void patchTxnSocketBindings(Document doc) {
        NodeList bindings = doc.getElementsByTagNameNS("*", "socket-binding");
        if (bindings.getLength() == 0) {
            bindings = doc.getElementsByTagName("socket-binding");
        }
        for (int i = 0; i < bindings.getLength(); i++) {
            if (bindings.item(i) instanceof Element el) {
                String name = el.getAttribute("name");
                if ("txn-recovery-environment".equals(name)) {
                    el.setAttribute("port", "${jboss.txn.recovery.port:14712}");
                } else if ("txn-status-manager".equals(name)) {
                    el.setAttribute("port", "${jboss.txn.status.port:14713}");
                }
            }
        }
    }

    private static Element createElement(Document doc, String namespaceUri, String localName) {
        return namespaceUri != null ? doc.createElementNS(namespaceUri, localName) : doc.createElement(localName);
    }

    private static Element findFirstByLocalName(Element root, String targetLocalName) {
        NodeList list = root.getElementsByTagNameNS("*", targetLocalName);
        if (list.getLength() > 0 && list.item(0) instanceof Element el) {
            return el;
        }
        NodeList noNs = root.getElementsByTagName(targetLocalName);
        if (noNs.getLength() > 0 && noNs.item(0) instanceof Element el) {
            return el;
        }
        return null;
    }

    private static String localName(Element el) {
        return el.getLocalName() != null ? el.getLocalName() : el.getTagName();
    }
}
