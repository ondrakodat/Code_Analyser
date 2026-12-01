package io.github.ondrakodat.codevisualiser.project;

import java.util.Locale;

import io.github.ondrakodat.codevisualiser.repository.RepositoryImportException;
import io.github.ondrakodat.codevisualiser.repository.RepositoryImporter;
import io.github.ondrakodat.codevisualiser.repository.RepositoryMetadata;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "code-visualiser.import.worker-enabled", havingValue = "true", matchIfMissing = true)
class ProjectImportWorker {

    private static final Logger LOG = LoggerFactory.getLogger(ProjectImportWorker.class);

    private final AnalysisRunStore runs;
    private final RepositoryImporter importer;

    ProjectImportWorker(AnalysisRunStore runs, RepositoryImporter importer) {
        this.runs = runs;
        this.importer = importer;
    }

    @Scheduled(fixedDelay = 1_000)
    void processNext() {
        runs.expireAbandoned();
        runs.claimNext().ifPresent(this::runImport);
    }

    private void runImport(AnalysisRunStore.ClaimedImport run) {
        RepositoryMetadata metadata;
        try {
            metadata = importer.importRepository(run.repositoryUrl()).metadata();
        } catch (RepositoryImportException exception) {
            runs.fail(run.id(), exception.code().name().toLowerCase(Locale.ROOT));
            return;
        } catch (RuntimeException exception) {
            LOG.warn("Repository import {} failed ({})", run.id(), exception.getClass().getSimpleName());
            runs.fail(run.id(), "import_failed");
            return;
        }
        runs.succeed(run.id(), metadata);
    }
}
