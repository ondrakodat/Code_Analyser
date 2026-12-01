package io.github.ondrakodat.codevisualiser.repository;

public final class RepositoryImportException extends RuntimeException {

    private final Code code;

    public RepositoryImportException(Code code) {
        super(code.name());
        this.code = code;
    }

    public Code code() {
        return code;
    }

    public enum Code {
        REPOSITORY_NOT_ALLOWED,
        DESTINATION_BLOCKED,
        REPOSITORY_UNAVAILABLE,
        IMPORT_LIMIT_EXCEEDED,
        IMPORT_TIMED_OUT,
        WORKSPACE_FAILURE
    }
}
