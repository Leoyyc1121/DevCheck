package edu.devcheck.it;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashSet;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.*;

class EvaluationManifestTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Path BASE = Path.of(System.getProperty("devcheck.it.repo.root", ".."),
            "fixtures", "ai-evaluation");

    private static JsonNode checkedFile(JsonNode entry, String filename) throws Exception {
        assertEquals(filename, entry.path("path").asText());
        var bytes = Files.readAllBytes(BASE.resolve(filename));
        assertEquals(entry.path("sha256").asText(),
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)),filename);
        return JSON.readTree(bytes);
    }

    @Test void tenDistinctDraftInputsAndIndependentExpectations() throws Exception {
        var manifest = JSON.readTree(BASE.resolve("manifest.json").toFile());
        var expected = checkedFile(manifest.path("oracles"),"expected.json");
        var ids = new HashSet<String>();
        assertEquals(10, expected.size());
        for (var entry : manifest.path("cases")) {
            var id = entry.path("id").asText();
            assertTrue(id.matches("Q(0[1-9]|10)") && ids.add(id));
            assertEquals(id,entry.path("oracleKey").asText());
            var input = checkedFile(entry.path("input"),id+".json");
            assertEquals("AC-"+id,input.path("acId").asText());
            assertEquals(1,input.path("revision").asInt());
            assertFalse(input.path("requirement").asText().isBlank());
            assertEquals(1,input.path("sources").size());
            assertEquals("src-"+id,input.at("/sources/0/sourceId").asText());
            assertEquals("src-"+id,expected.path(id).at("/requiredSourceRefs/0").asText());
            assertTrue(expected.path(id).path("javaArgumentAndExpectation").size() >= 2);
            assertFalse(input.has("javaArgumentAndExpectation"));
        }
        var plan = manifest.path("plan");
        assertEquals(10,ids.size());
        assertEquals(ids.size(),plan.path("firstAttempts").asInt());
        var repeats = new HashSet<String>();
        for (var id : plan.path("repeatIds"))
            assertTrue(ids.contains(id.asText()) && repeats.add(id.asText()));
        assertEquals(3,repeats.size());
        assertEquals(2,plan.path("extraAttemptsPerRepeat").asInt());
        assertEquals(16,plan.path("total").asInt());
    }
}
