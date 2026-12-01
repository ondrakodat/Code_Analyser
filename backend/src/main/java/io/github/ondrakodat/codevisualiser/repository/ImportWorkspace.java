package io.github.ondrakodat.codevisualiser.repository;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.DosFileAttributeView;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.WORKSPACE_FAILURE;

final class ImportWorkspace implements AutoCloseable {

    private final Path directory;

    ImportWorkspace() {
        try {
            directory = Files.createTempDirectory("code-visualiser-import-");
        } catch (IOException exception) {
            throw new RepositoryImportException(WORKSPACE_FAILURE);
        }
    }

    Path directory() {
        return directory;
    }

    @Override
    public void close() {
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    deleteFile(file, attributes);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path path, IOException failure) throws IOException {
                    if (failure != null) {
                        throw failure;
                    }
                    Files.delete(path);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exception) {
            throw new RepositoryImportException(WORKSPACE_FAILURE);
        }
    }

    private static void deleteFile(Path file, BasicFileAttributes attributes) throws IOException {
        try {
            Files.delete(file);
        } catch (AccessDeniedException exception) {
            // JGit marks completed pack and index files read-only on Windows.
            DosFileAttributeView dos = Files.getFileAttributeView(file, DosFileAttributeView.class,
                    LinkOption.NOFOLLOW_LINKS);
            if (!attributes.isRegularFile() || dos == null || !dos.readAttributes().isReadOnly()) {
                throw exception;
            }
            dos.setReadOnly(false);
            Files.delete(file);
        }
    }
}
