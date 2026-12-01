package io.github.ondrakodat.codevisualiser.repository;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.regex.Pattern;

import jakarta.annotation.PreDestroy;
import org.apache.http.conn.ConnectTimeoutException;
import org.eclipse.jgit.errors.TooLargeObjectInPackException;
import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.transport.FetchConnection;
import org.eclipse.jgit.transport.TagOpt;
import org.eclipse.jgit.transport.Transport;
import org.eclipse.jgit.transport.TransportHttp;
import org.eclipse.jgit.transport.URIish;
import org.springframework.stereotype.Component;

import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.DESTINATION_BLOCKED;
import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.IMPORT_LIMIT_EXCEEDED;
import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.IMPORT_TIMED_OUT;
import static io.github.ondrakodat.codevisualiser.repository.RepositoryImportException.Code.REPOSITORY_UNAVAILABLE;

@Component
public class RepositoryImporter {

    private static final String HEADS_PREFIX = "refs/heads/";
    private static final Pattern DISPLAY_BRANCH = Pattern.compile("[A-Za-z0-9._/-]{1,255}");

    private final ImportDestinationPolicy policy;
    private final ScheduledExecutorService deadlines = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().daemon().name("git-import-deadline").factory());

    public RepositoryImporter(ImportDestinationPolicy policy) {
        this.policy = policy;
    }

    public RepositoryMetadata importRepository(String repositoryUrl) {
        URI uri = policy.requireAllowedUrl(repositoryUrl);
        ImportBudget budget = new ImportBudget();
        try (ImportWorkspace workspace = new ImportWorkspace();
             BoundedGitRepository repository = new BoundedGitRepository(workspace.directory());
             PinnedGitHttp http = new PinnedGitHttp(uri, policy, budget, deadlines)) {
            repository.create(true);
            Head head = fetch(repository, uri, http, budget);
            return RepositoryScanner.scan(repository, head.commit(), head.defaultBranch(), budget);
        } catch (IOException | URISyntaxException exception) {
            throw safeFailure(exception, budget);
        }
    }

    private static Head fetch(BoundedGitRepository repository, URI uri, PinnedGitHttp http, ImportBudget budget)
            throws IOException, URISyntaxException {
        try (Transport transport = Transport.open(repository, new URIish(uri.toASCIIString()))) {
            if (!(transport instanceof TransportHttp https)) {
                throw new RepositoryImportException(DESTINATION_BLOCKED);
            }
            https.setHttpConnectionFactory(http);
            https.setCredentialsProvider(null);
            https.setTagOpt(TagOpt.NO_TAGS);
            https.setDepth(1);
            https.setFetchThin(false);
            https.setCheckFetchedObjects(true);
            try (FetchConnection connection = https.openFetch(List.of(), Constants.HEAD)) {
                Ref head = connection.getRef(Constants.HEAD);
                if (head == null || head.getObjectId() == null) {
                    throw new RepositoryImportException(REPOSITORY_UNAVAILABLE);
                }
                connection.fetch(budget, List.of(head), Set.of());
                return new Head(head.getObjectId(), defaultBranch(head));
            }
        }
    }

    private static String defaultBranch(Ref head) {
        String target = head.getTarget().getName();
        if (!target.startsWith(HEADS_PREFIX)) {
            return null;
        }
        String name = target.substring(HEADS_PREFIX.length());
        return DISPLAY_BRANCH.matcher(name).matches() ? name : null;
    }

    private record Head(ObjectId commit, String defaultBranch) {
    }

    private static RepositoryImportException safeFailure(Exception exception, ImportBudget budget) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof RepositoryImportException failure) {
                return failure;
            }
            if (cause instanceof TooLargeObjectInPackException) {
                return new RepositoryImportException(IMPORT_LIMIT_EXCEEDED);
            }
            if (cause instanceof SocketTimeoutException || cause instanceof ConnectTimeoutException) {
                return new RepositoryImportException(IMPORT_TIMED_OUT);
            }
        }
        budget.requireTime();
        return new RepositoryImportException(REPOSITORY_UNAVAILABLE);
    }

    @PreDestroy
    void shutdown() {
        deadlines.shutdownNow();
    }
}
