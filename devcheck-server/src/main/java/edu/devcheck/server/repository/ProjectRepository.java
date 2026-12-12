package edu.devcheck.server.repository;

import com.fasterxml.jackson.core.type.TypeReference;
import edu.devcheck.contracts.ContentHashes;
import edu.devcheck.server.dto.ApiDtos.CriterionDto;
import edu.devcheck.server.dto.ApiDtos.CriterionInputDto;
import edu.devcheck.server.dto.ApiDtos.MappingDto;
import edu.devcheck.server.dto.ApiDtos.ProjectDto;
import edu.devcheck.server.dto.ApiDtos.ProjectInputDto;
import edu.devcheck.server.dto.ApiDtos.ProjectStateDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotDto;
import edu.devcheck.server.dto.ApiDtos.SnapshotInputDto;
import edu.devcheck.server.dto.ApiDtos.SourceChunkDto;
import edu.devcheck.server.dto.ApiDtos.SourceFileDto;
import edu.devcheck.server.entity.AcceptanceCriterionEntity;
import edu.devcheck.server.entity.AcceptanceMappingEntity;
import edu.devcheck.server.entity.ProjectEntity;
import edu.devcheck.server.entity.SourceSnapshotEntity;
import edu.devcheck.server.persistence.TransactionRunner;
import edu.devcheck.server.support.DevCheckApiException;
import edu.devcheck.server.support.DevCheckJson;
import edu.devcheck.server.support.HashingAndSanitizer;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import jakarta.persistence.PersistenceException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Public repository port for Projects, versioned AcceptanceCriteria, immutable SourceSnapshots,
 * and human-confirmed AcceptanceMappings.
 */
@ApplicationScoped
public class ProjectRepository {
    public static final int MAX_TOTAL_SNAPSHOT_CHUNKS_BYTES = 32 * 1024;
    private static final TypeReference<List<String>> STRING_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<SourceFileDto>> MANIFEST_LIST_TYPE = new TypeReference<>() {};
    private static final TypeReference<List<SourceChunkDto>> CHUNK_LIST_TYPE = new TypeReference<>() {};

    private TransactionRunner tx;

    protected ProjectRepository() {
    }

    @Inject
    public ProjectRepository(TransactionRunner tx) {
        this.tx = tx;
    }

    public ProjectDto createProject(ProjectInputDto input) {
        if (input == null || input.name() == null || input.name().isBlank()) {
            throw DevCheckApiException.invalidInput("Project name must not be blank");
        }
        Instant now = Instant.now();
        String projectId = HashingAndSanitizer.newId("proj");
        return tx.inRequiredTx(em -> {
            ProjectEntity entity = new ProjectEntity(projectId, input.name().trim(), now);
            em.persist(entity);
            return toProjectDto(entity);
        });
    }

    public List<ProjectDto> listProjects() {
        return tx.inRequiredTx(em -> em.createQuery(
                        "SELECT p FROM ProjectEntity p ORDER BY p.createdAt ASC, p.id ASC",
                        ProjectEntity.class)
                .getResultList()
                .stream()
                .map(ProjectRepository::toProjectDto)
                .toList());
    }

    public Optional<ProjectDto> findProject(String projectId) {
        return tx.inRequiredTx(em -> {
            ProjectEntity p = em.find(ProjectEntity.class, projectId);
            return p == null ? Optional.empty() : Optional.of(toProjectDto(p));
        });
    }

    public ProjectStateDto getProjectState(String projectId) {
        return tx.inRequiredTx(em -> {
            ProjectEntity project = requireProject(em, projectId, LockModeType.NONE);
            List<CriterionDto> latestCriteria = findCurrentCriteriaInTx(em, projectId);
            return new ProjectStateDto(
                    toProjectDto(project),
                    latestCriteria,
                    project.getLatestSnapshotId());
        });
    }

    public CriterionDto saveCriterion(String projectId, CriterionInputDto input) {
        if (input.acId() == null || input.acId().isBlank()) {
            throw DevCheckApiException.invalidInput("acId must not be blank");
        }
        if (input.text() == null || input.text().isBlank()) {
            throw DevCheckApiException.invalidInput("Criterion text must not be blank");
        }
        if (input.expectedRevision() < 0) {
            throw DevCheckApiException.invalidInput("expectedRevision must be >= 0");
        }
        for (String selectedPath : input.selectedPaths()) {
            if (selectedPath == null || selectedPath.isBlank()) {
                throw DevCheckApiException.invalidInput("selectedPaths elements must not be blank");
            }
        }

        try {
            return tx.inRequiredTx(em -> {
                requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);
                Integer currentRev = findMaxRevisionInTx(em, projectId, input.acId());
                if (input.expectedRevision() == 0) {
                    if (currentRev != null) {
                        throw DevCheckApiException.snapshotConflict(
                                "Criterion '" + input.acId() + "' already exists at revision " + currentRev);
                    }
                } else {
                    if (currentRev == null || currentRev != input.expectedRevision()) {
                        throw DevCheckApiException.snapshotConflict(
                                "Expected revision " + input.expectedRevision() + " does not match current revision "
                                        + (currentRev == null ? 0 : currentRev));
                    }
                }

                int nextRevision = input.expectedRevision() + 1;
                AcceptanceCriterionEntity entity = new AcceptanceCriterionEntity(
                        HashingAndSanitizer.newId("crit"),
                        projectId,
                        input.acId(),
                        nextRevision,
                        input.text(),
                        DevCheckJson.toJson(input.selectedPaths()),
                        Instant.now());
                em.persist(entity);
                em.flush();
                return toCriterionDto(entity);
            });
        } catch (PersistenceException e) {
            throw DevCheckApiException.snapshotConflict("Concurrent criterion revision conflict");
        }
    }

    public CriterionDto getCriterion(String projectId, String acId, Integer revisionOrNull) {
        return tx.inRequiredTx(em -> {
            requireProject(em, projectId, LockModeType.NONE);
            if (revisionOrNull == null) {
                List<AcceptanceCriterionEntity> rows = em.createQuery(
                                "SELECT c FROM AcceptanceCriterionEntity c "
                                        + "WHERE c.projectId = :pid AND c.stableId = :aid "
                                        + "ORDER BY c.revision DESC",
                                AcceptanceCriterionEntity.class)
                        .setParameter("pid", projectId)
                        .setParameter("aid", acId)
                        .setMaxResults(1)
                        .getResultList();
                if (rows.isEmpty()) {
                    throw DevCheckApiException.notFound("Criterion not found: " + acId);
                }
                return toCriterionDto(rows.get(0));
            }
            Optional<AcceptanceCriterionEntity> exact = findCriterionExactInTx(em, projectId, acId, revisionOrNull);
            if (exact.isEmpty()) {
                throw DevCheckApiException.notFound(
                        "Criterion not found: " + acId + " at revision " + revisionOrNull);
            }
            return toCriterionDto(exact.get());
        });
    }

    private static String relativePath(String path) {
        try {
            return ContentHashes.relativePath(path);
        } catch (IllegalArgumentException e) {
            throw DevCheckApiException.invalidInput(e.getMessage());
        }
    }

    public SnapshotDto createSnapshot(String projectId, SnapshotInputDto input, String requestedSnapshotIdOrNull) {
        Map<String, String> manifest = new LinkedHashMap<>();
        for (SourceFileDto file : input.manifest()) {
            if (manifest.put(relativePath(file.path()), file.sha256()) != null) {
                throw DevCheckApiException.snapshotConflict(
                        "Conflicting duplicate manifest path in snapshot: " + file.path());
            }
        }
        Set<String> chunkSourceIds = new HashSet<>();
        int totalChunkBytes = 0;
        for (SourceChunkDto chunk : input.chunks()) {
            if (!manifest.containsKey(relativePath(chunk.path()))) {
                throw DevCheckApiException.invalidInput("Chunk path is missing from the snapshot manifest");
            }
            if (!chunkSourceIds.add(chunk.sourceId())) {
                throw DevCheckApiException.snapshotConflict(
                        "Conflicting duplicate sourceId in snapshot chunks: " + chunk.sourceId());
            }
            totalChunkBytes += chunk.text().getBytes(StandardCharsets.UTF_8).length;
        }
        if (totalChunkBytes > MAX_TOTAL_SNAPSHOT_CHUNKS_BYTES) {
            throw DevCheckApiException.invalidInput(
                    "Snapshot chunks exceed 32 KiB total limit (" + totalChunkBytes + " bytes)");
        }

        String contentHashesDigest = ContentHashes.manifest(manifest);
        if (requestedSnapshotIdOrNull != null && requestedSnapshotIdOrNull.length() > 128) {
            throw DevCheckApiException.invalidInput("Snapshot ID exceeds 128 characters");
        }
        String manifestJson = DevCheckJson.toJson(input.manifest());
        String chunksJson = DevCheckJson.toJson(input.chunks());

        return tx.inRequiredTx(em -> {
            ProjectEntity project = requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);
            String snapshotId = (requestedSnapshotIdOrNull != null && !requestedSnapshotIdOrNull.isBlank())
                    ? requestedSnapshotIdOrNull.trim()
                    : HashingAndSanitizer.newId("snap");

            SourceSnapshotEntity existing = em.find(SourceSnapshotEntity.class, snapshotId);
            if (existing != null) {
                if (existing.getProjectId().equals(projectId)
                        && existing.getManifestJson().equals(manifestJson)
                        && existing.getSelectedChunksJson().equals(chunksJson)) {
                    return toSnapshotDto(existing);
                }
                throw DevCheckApiException.snapshotConflict("Snapshot ID already exists and is immutable: " + snapshotId);
            }

            SourceSnapshotEntity snapshot = new SourceSnapshotEntity(
                    snapshotId,
                    projectId,
                    manifestJson,
                    contentHashesDigest,
                    chunksJson,
                    Instant.now());
            em.persist(snapshot);
            project.setLatestSnapshotId(snapshotId);
            em.flush();
            return toSnapshotDto(snapshot);
        });
    }

    public SnapshotDto getSnapshot(String projectId, String snapshotId) {
        return tx.inRequiredTx(em -> {
            requireProject(em, projectId, LockModeType.NONE);
            SourceSnapshotEntity snapshot = em.find(SourceSnapshotEntity.class, snapshotId);
            if (snapshot == null || !snapshot.getProjectId().equals(projectId)) {
                throw DevCheckApiException.notFound("Snapshot not found: " + snapshotId);
            }
            return toSnapshotDto(snapshot);
        });
    }

    public MappingDto saveMapping(String projectId, MappingDto input) {
        if (input.revision() < 1) {
            throw DevCheckApiException.snapshotConflict("Criterion revision must exist (>= 1)");
        }
        return tx.inRequiredTx(em -> {
            requireProject(em, projectId, LockModeType.PESSIMISTIC_WRITE);
            Optional<AcceptanceCriterionEntity> criterionOpt = findCriterionExactInTx(
                    em, projectId, input.acId(), input.revision());
            if (criterionOpt.isEmpty()) {
                throw DevCheckApiException.snapshotConflict(
                        "Criterion '" + input.acId() + "' revision " + input.revision() + " does not exist");
            }

            String keysJson = DevCheckJson.toJson(input.requiredTestcaseKeys());
            Optional<AcceptanceMappingEntity> latest = latestMapping(em, projectId, input.acId(), input.revision());
            int version = latest.map(AcceptanceMappingEntity::getMappingVersion).orElse(0);
            if (latest.isPresent() && latest.get().getRequiredTestcaseKeysJson().equals(keysJson)
                    && latest.get().getReviewer().equals(input.reviewer())) {
                return toMappingDto(latest.get());
            }
            int expected = input.mappingVersion() == null ? 0 : input.mappingVersion();
            if (expected != version) {
                throw DevCheckApiException.snapshotConflict("Reload mapping version " + version + " before editing");
            }

            AcceptanceMappingEntity created = new AcceptanceMappingEntity(
                    HashingAndSanitizer.newId("map"),
                    projectId,
                    input.acId(),
                    input.revision(),
                    keysJson,
                    input.reviewer(),
                    Instant.now(), version + 1);
            em.persist(created);
            em.flush();
            return toMappingDto(created);
        });
    }

    static Optional<AcceptanceMappingEntity> latestMapping(EntityManager em, String projectId,
                                                           String acId, int revision) {
        return em.createQuery("SELECT m FROM AcceptanceMappingEntity m WHERE m.projectId = :pid "
                        + "AND m.acId = :aid AND m.acRevision = :rev ORDER BY m.mappingVersion DESC",
                        AcceptanceMappingEntity.class)
                .setParameter("pid", projectId)
                .setParameter("aid", acId)
                .setParameter("rev", revision)
                .setMaxResults(1)
                .getResultList().stream().findFirst();
    }

    public List<MappingDto> mappingHistory(String projectId, String acId, int revision) {
        return tx.inRequiredTx(em -> {
            requireProject(em, projectId, LockModeType.NONE);
            return em.createQuery("SELECT m FROM AcceptanceMappingEntity m WHERE m.projectId = :pid "
                            + "AND m.acId = :aid AND m.acRevision = :rev ORDER BY m.mappingVersion",
                            AcceptanceMappingEntity.class)
                    .setParameter("pid", projectId)
                    .setParameter("aid", acId)
                    .setParameter("rev", revision)
                    .getResultList().stream().map(ProjectRepository::toMappingDto).toList();
        });
    }

    public List<MappingDto> findMappings(String projectId, String acIdOrNull, Integer revisionOrNull) {
        return tx.inRequiredTx(em -> {
            requireProject(em, projectId, LockModeType.NONE);
            String query = """
                    SELECT m FROM AcceptanceMappingEntity m WHERE m.projectId = :pid
                      AND (:aid IS NULL OR m.acId = :aid)
                      AND m.acRevision = COALESCE(:rev, (SELECT MAX(c.revision) FROM AcceptanceCriterionEntity c
                          WHERE c.projectId = m.projectId AND c.stableId = m.acId))
                      AND m.mappingVersion = (SELECT MAX(v.mappingVersion) FROM AcceptanceMappingEntity v
                          WHERE v.projectId = m.projectId AND v.acId = m.acId AND v.acRevision = m.acRevision)
                    ORDER BY m.acId
                    """;
            return em.createQuery(query, AcceptanceMappingEntity.class)
                    .setParameter("pid", projectId)
                    .setParameter("aid", acIdOrNull)
                    .setParameter("rev", revisionOrNull)
                    .getResultList().stream().map(ProjectRepository::toMappingDto).toList();
        });
    }

    public static ProjectEntity requireProject(EntityManager em, String projectId, LockModeType lockMode) {
        ProjectEntity project = em.find(ProjectEntity.class, projectId, lockMode);
        if (project == null) {
            throw DevCheckApiException.notFound("Project not found: " + projectId);
        }
        return project;
    }

    public static Integer findMaxRevisionInTx(EntityManager em, String projectId, String acId) {
        return em.createQuery(
                        "SELECT MAX(c.revision) FROM AcceptanceCriterionEntity c "
                                + "WHERE c.projectId = :pid AND c.stableId = :aid",
                        Integer.class)
                .setParameter("pid", projectId)
                .setParameter("aid", acId)
                .getSingleResult();
    }

    public static Optional<AcceptanceCriterionEntity> findCriterionExactInTx(
            EntityManager em, String projectId, String acId, int revision) {
        List<AcceptanceCriterionEntity> rows = em.createQuery(
                        "SELECT c FROM AcceptanceCriterionEntity c "
                                + "WHERE c.projectId = :pid AND c.stableId = :aid AND c.revision = :rev",
                        AcceptanceCriterionEntity.class)
                .setParameter("pid", projectId)
                .setParameter("aid", acId)
                .setParameter("rev", revision)
                .getResultList();
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.get(0));
    }

    private static List<CriterionDto> findCurrentCriteriaInTx(EntityManager em, String projectId) {
        List<AcceptanceCriterionEntity> all = em.createQuery(
                        "SELECT c FROM AcceptanceCriterionEntity c "
                                + "WHERE c.projectId = :pid "
                                + "ORDER BY c.stableId ASC, c.revision DESC",
                        AcceptanceCriterionEntity.class)
                .setParameter("pid", projectId)
                .getResultList();
        Map<String, AcceptanceCriterionEntity> latestByStableId = new LinkedHashMap<>();
        for (AcceptanceCriterionEntity entity : all) {
            latestByStableId.putIfAbsent(entity.getStableId(), entity);
        }
        return latestByStableId.values().stream()
                .map(ProjectRepository::toCriterionDto)
                .toList();
    }

    public static ProjectDto toProjectDto(ProjectEntity entity) {
        return new ProjectDto(entity.getId(), entity.getName(), entity.getCreatedAt().toString());
    }

    public static CriterionDto toCriterionDto(AcceptanceCriterionEntity entity) {
        return new CriterionDto(
                entity.getStableId(),
                entity.getRevision(),
                entity.getText(),
                DevCheckJson.fromJson(entity.getSelectedFilesJson(), STRING_LIST_TYPE));
    }

    public static SnapshotDto toSnapshotDto(SourceSnapshotEntity entity) {
        return new SnapshotDto(
                entity.getId(),
                DevCheckJson.fromJson(entity.getManifestJson(), MANIFEST_LIST_TYPE),
                DevCheckJson.fromJson(entity.getSelectedChunksJson(), CHUNK_LIST_TYPE));
    }

    public static MappingDto toMappingDto(AcceptanceMappingEntity entity) {
        return new MappingDto(
                entity.getAcId(),
                entity.getAcRevision(),
                DevCheckJson.fromJson(entity.getRequiredTestcaseKeysJson(), STRING_LIST_TYPE),
                entity.getReviewer(), entity.getMappingVersion());
    }
}
