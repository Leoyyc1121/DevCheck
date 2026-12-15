package edu.devcheck.local;

import edu.devcheck.contracts.ContentHashes;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.IOException;
import java.nio.file.*;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class TestCatalogTest {
    static final String CODE="""
            package demo;
            import org.junit.jupiter.api.Test;
            class PriceTest {
                // @Test void notReal() {}
                @Test void negative(){}
                @Test static void invalid(){}
                @Test void injected(String s){}
                class Inner { @org.junit.jupiter.api.Test void limit(){} }
            }
            """;

    @Test void onlyParsedTestsAreOffered(@TempDir Path project) throws Exception {
        Files.writeString(project.resolve("pom.xml"),"<project><artifactId>sample</artifactId></project>");
        var dir=Files.createDirectories(project.resolve("src/test/java/demo"));
        Files.writeString(dir.resolve("PriceTest.java"),CODE);
        Files.writeString(dir.resolve("Broken.java"),"class Broken {");
        var catalog=TestCatalog.scan(new Workspace(project));
        assertEquals(List.of("demo.PriceTest#negative","demo.PriceTest$Inner#limit"),catalog.keys());
        assertEquals(1,catalog.unavailable());
        assertTrue(TestCatalog.methods("class Other {@Test void notJUnit(){}}").isEmpty());
    }

    @Test void renameIsASeparateValidatedPreview() throws Exception {
        String path="src/test/java/demo/PriceTest.java";
        var source=new Review.Draft(path,CODE,ContentHashes.utf8(CODE));
        var preview=TestCatalog.separate(source,"AC-2");
        assertNotEquals(source.path(),preview.path());
        assertEquals(CODE,source.code());
        assertEquals(ContentHashes.utf8(preview.code()),preview.hash());
        assertEquals(preview,TestCatalog.separate(source,"AC-2"));
        assertNotEquals(preview.path(),TestCatalog.separate(source,"AC-1").path());
        String other=CODE.replace("void negative(){}","void negative(){new PriceTest();}");
        assertThrows(IOException.class,()->TestCatalog.separate(new Review.Draft(path,other,ContentHashes.utf8(other)),"AC-1"));
        assertThrows(IOException.class,()->TestCatalog.separate(new Review.Draft(path,CODE,"broken"),"AC-1"));
    }

    @Test void xmlKeysKeepInvocationNamesAndRejectEntities(){
        String xml="<testsuite tests='1'><testcase classname='demo.PriceTest' name='limit(int)[2]'/></testsuite>";
        assertEquals(List.of("demo.PriceTest#limit(int)[2]"),MavenRunner.testKeys(xml));
        assertTrue(MavenRunner.testKeys("<!DOCTYPE testsuite SYSTEM 'file:///unused'>"+xml).isEmpty());
        assertTrue(MavenRunner.testKeys(xml.replace("tests='1'","tests='2'")).isEmpty());
    }
}
