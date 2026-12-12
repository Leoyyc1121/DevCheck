package edu.devcheck.server;

import edu.devcheck.server.dto.ApiDtos.ChangeJobDto;
import edu.devcheck.server.dto.ApiDtos.CriterionInputDto;
import edu.devcheck.server.dto.ApiDtos.DraftJobDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectInputDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotInputDto;
import edu.devcheck.server.dto.ApiDtos.TestRunDto;
import edu.devcheck.server.rest.HealthResource;
import edu.devcheck.server.rest.JobResource;
import edu.devcheck.server.rest.ProjectResource;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.HashingAndSanitizer;
import edu.devcheck.server.support.OpenApiSchemaValidator;
import edu.devcheck.server.support.ServerConfig;
import org.jboss.resteasy.spi.metadata.ResourceBuilder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenApiAndDtoValidationTest {
    private static final String VALID_SHA256 = "a".repeat(64);
    private static final String VALID_COMMIT_SHA = "b".repeat(40);

    @AfterEach
    void restoreModeProperty() {
        System.clearProperty("devcheck.mode");
    }

    @Test
    void rejectsUnknownAdditionalPropertiesAndTypeCoercion() {
        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"name\":\"Demo\",\"extra\":true}", "ProjectInput", ProjectInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"name\":123}", "ProjectInput", ProjectInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"acId\":\"AC-01\",\"text\":\"Valid\",\"expectedRevision\":\"0\",\"selectedPaths\":[]}",
                "CriterionInput", CriterionInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"acId\":\"AC-01\",\"text\":\"Valid\",\"expectedRevision\":-1,\"selectedPaths\":[]}",
                "CriterionInput", CriterionInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"snapshotId\":\"s1\",\"acId\":\"AC-1\",\"revision\":1,\"idempotencyKey\":\"k1\",\"unexpected\":1}",
                "DraftJob", DraftJobDto.class));
    }

    @Test
    void rejectsBlankStringsMalformedJsonAndPatternViolations() {
        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "", "ProjectInput", ProjectInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{bad json", "ProjectInput", ProjectInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"name\":\"   \"}", "ProjectInput", ProjectInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"acId\":\"AC-01\",\"text\":\"   \",\"expectedRevision\":0,\"selectedPaths\":[]}",
                "CriterionInput", CriterionInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"manifest\":[{\"path\":\"src/A.java\",\"sha256\":\"NOT_HEX\"}],\"chunks\":[]}",
                "SnapshotInput", SnapshotInputDto.class));

        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                "{\"baselineCommitSha\":\"invalid-sha\",\"workingTreeSnapshotId\":\"t1\","
                        + "\"idempotencyKey\":\"k1\",\"changes\":[],\"impacts\":[],\"sources\":[]}",
                "ChangeJob", ChangeJobDto.class));
    }

    @Test
    void enforcesChunkItemBoundsAndValidatesComplexPayloads() {
        StringBuilder nineChunks = new StringBuilder("{\"manifest\":[],\"chunks\":[");
        for (int i = 0; i < 9; i++) {
            if (i > 0) {
                nineChunks.append(',');
            }
            nineChunks.append("{\"sourceId\":\"s").append(i)
                    .append("\",\"path\":\"src/A.java\",\"startLine\":1,\"text\":\"x\"}");
        }
        nineChunks.append("]}");
        assertInvalidInput(() -> OpenApiSchemaValidator.parseAndValidate(
                nineChunks.toString(), "SnapshotInput", SnapshotInputDto.class));

        MappingDto mapping = OpenApiSchemaValidator.parseAndValidate(
                "{\"acId\":\"AC-1\",\"revision\":1,\"requiredTestcaseKeys\":[\"demo.PriceTest#ok\"],\"reviewer\":\"alice\"}",
                "Mapping", MappingDto.class);
        assertEquals("AC-1", mapping.acId());
        assertEquals(1, mapping.revision());

        String validTestRunJson = """
                {
                  "runId": "run-1",
                  "snapshotId": "snap-1",
                  "testSuiteHash": "%1$s",
                  "sourceHashBefore": "%1$s",
                  "sourceHashAfter": "%1$s",
                  "testHashBefore": "%1$s",
                  "testHashAfter": "%1$s",
                  "complete": true,
                  "exitCode": 0,
                  "runStatus": "FINISHED",
                  "criteria": [{"acId": "AC-1", "revision": 1}],
                  "reports": [{"path": "target/surefire-reports/TEST-A.xml", "sha256": "%1$s", "xml": "<testsuite/>"}]
                }
                """.formatted(VALID_SHA256);
        TestRunDto runDto = OpenApiSchemaValidator.parseAndValidate(validTestRunJson, "TestRun", TestRunDto.class);
        assertEquals("run-1", runDto.runId());
        assertTrue(runDto.complete());

        ChangeJobDto changeDto = OpenApiSchemaValidator.parseAndValidate("""
                {
                  "baselineCommitSha": "%s",
                  "workingTreeSnapshotId": "tree-1",
                  "idempotencyKey": "idem-1",
                  "changes": [{
                    "changeId": "c1",
                    "path": "src/main/java/demo/Price.java",
                    "type": "MODIFIED",
                    "layers": ["UNSTAGED"],
                    "sourceRefs": ["src-1"]
                  }],
                  "impacts": [{
                    "impactId": "i1",
                    "path": "src/main/java/demo/Order.java",
                    "reason": "Imports Price",
                    "sourceRefs": ["src-1"]
                  }],
                  "sources": [{
                    "sourceId": "src-1",
                    "path": "src/main/java/demo/Price.java",
                    "startLine": 1,
                    "text": "package demo;"
                  }]
                }
                """.formatted(VALID_COMMIT_SHA), "ChangeJob", ChangeJobDto.class);
        assertEquals(VALID_COMMIT_SHA, changeDto.baselineCommitSha());
    }

    @Test
    void serverModeNeverAllowsFixtureAndSanitizerRedactsSecrets() {
        assertEquals("REAL", ServerConfig.serverMode());

        System.setProperty("devcheck.mode", "FAKE");
        assertEquals("FAKE", ServerConfig.serverMode());

        System.setProperty("devcheck.mode", "FIXTURE");
        assertEquals("REAL", ServerConfig.serverMode());

        String dirty = "Failed calling upstream Authorization: Bearer sk-live-999999 and jdbc:postgresql://host/db?password=supersecret";
        String clean = HashingAndSanitizer.sanitizeText(dirty);
        assertFalse(clean.contains("sk-live-999999"));
        assertFalse(clean.contains("supersecret"));
        assertTrue(clean.contains("[REDACTED]"));
    }

    @Test
    void resteasyResourceBuilderResolvesPublicConstructorsOnAllJaxRsResources() {
        ResourceBuilder builder = new ResourceBuilder();
        assertNotNull(builder.getConstructor(HealthResource.class));
        assertNotNull(builder.getConstructor(ProjectResource.class));
        assertNotNull(builder.getConstructor(JobResource.class));
        assertNotNull(ResourceBuilder.rootResourceFromAnnotations(HealthResource.class));
        assertNotNull(ResourceBuilder.rootResourceFromAnnotations(ProjectResource.class));
        assertNotNull(ResourceBuilder.rootResourceFromAnnotations(JobResource.class));
    }

    private static void assertInvalidInput(Runnable action) {
        DevCheckApiException ex = assertThrows(DevCheckApiException.class, action::run);
        assertEquals(400, ex.httpStatus());
        assertEquals("INVALID_INPUT", ex.code());
    }
}
