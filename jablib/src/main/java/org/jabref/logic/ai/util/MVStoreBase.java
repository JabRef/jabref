package org.jabref.logic.ai.util;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.jabref.logic.util.NotificationService;

import org.h2.mvstore.MVStore;
import org.h2.mvstore.MVStoreException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This is a base class for the AI artifacts (summaries, chat messages, etc.).
/// It sets up and wraps an [MVStore], and also provides a way to load an *in-memory* storage in case there are problems while initializing the on-disk version.
/// It also uses a [NotificationService] to notify the user about errors.
public abstract class MVStoreBase implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(MVStoreBase.class);

    protected final MVStore mvStore;

    public MVStoreBase(Path path, NotificationService dialogService) {
        this.mvStore = openStore(path, dialogService);
    }

    protected MVStoreBase() {
        this.mvStore = openInMemoryStore();
    }

    private MVStore openStore(Path path, NotificationService dialogService) {
        try {
            Path directory = path.getParent();
            if (directory != null) {
                Files.createDirectories(directory);
            }
            return new MVStore.Builder()
                    .autoCommitDisabled()
                    .fileName(path.toString())
                    .open();
        } catch (IOException e) {
            LOGGER.error(errorMessageForOpening(), e);
            dialogService.notify(errorMessageForOpeningLocalized());
        } catch (MVStoreException e) {
            LOGGER.error(errorMessageForOpening(), e);
        }
        return openInMemoryStore();
    }

    private MVStore openInMemoryStore() {
        return new MVStore.Builder()
                .autoCommitDisabled()
                .fileName(null) // creates an in memory store
                .open();
    }

    public void commit() {
        mvStore.commit();
    }

    /// Discards everything written since the last [#commit()].
    public void rollback() {
        mvStore.rollback();
    }

    public void close() {
        mvStore.close();
    }

    protected abstract String errorMessageForOpening();

    protected abstract String errorMessageForOpeningLocalized();
}
