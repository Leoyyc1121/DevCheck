package edu.devcheck.contracts;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ContentHashesTest {
    @Test
    void canonicalManifestUsesTheSamePathsOnWindowsAndUnixAndExactContent() {
        String expected = "3d2c39823130e7969001c77e0c5a76a901341c908eba796c8aa9c03cd1a6ead8";
        String first = "1".repeat(64);
        String second = "2".repeat(64);
        assertEquals(expected, ContentHashes.manifest(Map.of("src\\b.java", second, "a.java", first)));
        assertEquals(expected, ContentHashes.manifest(Map.of("a.java", first, "src/b.java", second)));
        assertNotEquals(ContentHashes.utf8("a\r\n"), ContentHashes.utf8("a\n"));
        assertThrows(IllegalArgumentException.class,
                () -> ContentHashes.manifest(Map.of("a/b", first, "a\\b", second)));
        assertThrows(IllegalArgumentException.class, () -> ContentHashes.relativePath("../b"));
    }
}
