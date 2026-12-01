package io.github.ondrakodat.codevisualiser.repository;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RepositoryImporterTest {

    @Test
    void enforcesTheTransferLimitAcrossResponses() throws IOException {
        ImportBudget budget = new ImportBudget();
        try (InputStream first = new PinnedGitHttp.TransferLimitedStream(
                InputStream.nullInputStream(), budget)) {
            assertEquals(-1, first.read());
        }
        budget.addTransferredBytes((int) ImportBudget.MAX_TRANSFER_BYTES - 1);
        try (InputStream last = new PinnedGitHttp.TransferLimitedStream(
                new ByteArrayInputStream(new byte[] {1, 2}), budget)) {
            assertEquals(1, last.read());
            RepositoryImportException failure = assertThrows(RepositoryImportException.class, last::read);
            assertEquals(RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED, failure.code());
        }
    }

    @Test
    void checksThePackObjectCountBeforeParsing() throws IOException {
        byte[] allowed = packHeader(ImportBudget.MAX_PACK_OBJECTS);
        assertArrayEquals(allowed, BoundedGitRepository.requireBoundedPack(new ByteArrayInputStream(allowed))
                .readAllBytes());
        byte[] tooMany = packHeader(ImportBudget.MAX_PACK_OBJECTS + 1);
        RepositoryImportException failure = assertThrows(RepositoryImportException.class,
                () -> BoundedGitRepository.requireBoundedPack(new ByteArrayInputStream(tooMany)));
        assertEquals(RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED, failure.code());
    }

    @Test
    void removesItsWorkspaceWhenProcessingThrows() throws IOException {
        ImportWorkspace workspace = new ImportWorkspace();
        Path directory = workspace.directory();
        assertThrows(IllegalStateException.class, () -> {
            try (workspace) {
                Files.createDirectory(directory.resolve("objects"));
                Files.writeString(directory.resolve("objects/fixture"), "data");
                throw new IllegalStateException("fixture failure");
            }
        });
        assertFalse(Files.exists(directory));
    }

    @Test
    @EnabledIfSystemProperty(named = "git.import.live", matches = "true")
    void importsTheHeadOfASmallPublicRepository() {
        RepositoryImporter importer = new RepositoryImporter(new ImportDestinationPolicy("github.com"));
        try {
            RepositorySnapshot snapshot = importer.importRepository("https://github.com/octocat/Hello-World");
            RepositoryMetadata metadata = snapshot.metadata();
            assertTrue(metadata.commitId().matches("[a-f0-9]{40}"));
            assertTrue(metadata.fileCount() > 0);
            assertEquals(0, snapshot.javaSource().summary().discoveredFiles());
        } finally {
            importer.shutdown();
        }
    }

    private static byte[] packHeader(int objectCount) {
        return ByteBuffer.allocate(12).putInt(0x5041434b).putInt(2).putInt(objectCount).array();
    }
}
