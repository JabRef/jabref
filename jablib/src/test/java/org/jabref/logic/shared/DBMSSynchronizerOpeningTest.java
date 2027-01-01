package org.jabref.logic.shared;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.jabref.logic.bibtex.FieldPreferences;
import org.jabref.logic.citationkeypattern.GlobalCitationKeyPatterns;
import org.jabref.logic.util.CurrentThreadTaskExecutor;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.database.event.EntriesRemovedEvent;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.event.EntriesEventSource;
import org.jabref.model.util.DummyFileUpdateMonitor;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@NullMarked
class DBMSSynchronizerOpeningTest {

    private static final DBMSConnectionProperties PROPERTIES = new DBMSConnectionPropertiesBuilder()
            .setType(DBMSType.POSTGRESQL)
            .setHost("localhost")
            .setDatabase("literature")
            .createDBMSConnectionProperties();

    @TempDir
    Path offlineChangesDirectory;

    @Test
    void failedOpeningReleasesTheConnection() {
        AtomicBoolean closed = new AtomicBoolean();
        // Mockito cannot mock java.sql types on the module path
        Connection connection = (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, method, _) -> switch (method.getName()) {
            case "prepareStatement" ->
                    throw new SQLException("permission denied");
            case "close" -> {
                closed.set(true);
                yield null;
            }
            default ->
                    null;
        });

        DBMSSynchronizer synchronizer = createSynchronizer(connection);

        assertThrows(SQLException.class, synchronizer::openSharedDatabase);
        assertTrue(closed.get());
    }

    @Test
    void connectionIsKnownBeforeOpening() {
        DBMSSynchronizer synchronizer = createSynchronizer(mockConnection());

        assertEquals("literature", synchronizer.getDBName());
        assertEquals(PROPERTIES, synchronizer.getConnectionProperties());
    }

    /// Stands for an entry edited before the shared database has finished loading
    @Test
    void entryRemovedBeforeOpeningIsHandled() {
        DBMSSynchronizer synchronizer = createSynchronizer(mockConnection());

        assertDoesNotThrow(() -> synchronizer.listen(new EntriesRemovedEvent(List.of(new BibEntry()), EntriesEventSource.ENTRY_REPLACEMENT)));
    }

    // Mockito cannot mock java.sql types on the module path
    private static Connection mockConnection() {
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[] {Connection.class}, (_, _, _) -> null);
    }

    private DBMSSynchronizer createSynchronizer(Connection connection) {
        DatabaseConnection databaseConnection = mock(DatabaseConnection.class);
        when(databaseConnection.getConnection()).thenReturn(connection);
        when(databaseConnection.getProperties()).thenReturn(PROPERTIES);

        return new DBMSSynchronizer(
                new BibDatabaseContext(),
                databaseConnection,
                ',',
                mock(FieldPreferences.class),
                GlobalCitationKeyPatterns.fromPattern("[auth][year]"),
                new DummyFileUpdateMonitor(),
                "UserAndHost",
                new CurrentThreadTaskExecutor(),
                Runnable::run,
                Runnable::run,
                offlineChangesDirectory);
    }
}
