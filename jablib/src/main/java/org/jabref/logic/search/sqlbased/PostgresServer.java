package org.jabref.logic.search.sqlbased;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.jabref.model.search.PostgresConstants;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import static org.jabref.model.search.PostgresConstants.BIB_FIELDS_SCHEME;

public class PostgresServer implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(PostgresServer.class);
    private final @Nullable EmbeddedPostgres embeddedPostgres;
    private final @Nullable DataSource dataSource;

    public PostgresServer() {
        EmbeddedPostgres embeddedPostgres;
        try {
            embeddedPostgres = EmbeddedPostgres.builder()
                                               .setOutputRedirector(ProcessBuilder.Redirect.DISCARD)
                                               .start();
            LOGGER.debug("Postgres server started, connection port: {}", embeddedPostgres.getPort());
        } catch (IOException | IllegalStateException e) {
            // The library reports missing binaries and a failing initdb as IllegalStateException
            LOGGER.error("Could not start Postgres server", e);
            this.embeddedPostgres = null;
            this.dataSource = null;
            return;
        }

        this.embeddedPostgres = embeddedPostgres;
        this.dataSource = embeddedPostgres.getPostgresDatabase();
        addTrigramExtension();
        createScheme();
        addFunctions();
    }

    private void createScheme() {
        try (Connection connection = getConnection()) {
            LOGGER.debug("Creating scheme for bib fields");
            connection.createStatement().execute("DROP SCHEMA IF EXISTS " + BIB_FIELDS_SCHEME);
            connection.createStatement().execute("CREATE SCHEMA " + BIB_FIELDS_SCHEME);
        } catch (SQLException e) {
            LOGGER.error("Could not create scheme for bib fields", e);
        }
    }

    private void addTrigramExtension() {
        try (Connection connection = getConnection()) {
            LOGGER.debug("Adding trigram extension to Postgres server");
            connection.createStatement().execute("CREATE EXTENSION IF NOT EXISTS pg_trgm");
        } catch (SQLException e) {
            LOGGER.error("Could not add trigram extension to Postgres server", e);
        }
    }

    private void addFunctions() {
        try (Connection connection = getConnection()) {
            LOGGER.debug("Adding functions to Postgres server");
            for (String function : PostgresConstants.POSTGRES_FUNCTIONS) {
                connection.createStatement().execute(function);
            }
        } catch (SQLException e) {
            LOGGER.error("Could not add functions to Postgres server", e);
        }
    }

    public boolean isRunning() {
        return dataSource != null;
    }

    /// @throws SQLException if the server could not be started or does not accept the connection
    public Connection getConnection() throws SQLException {
        if (dataSource == null) {
            throw new SQLException("Postgres server is not running");
        }
        return dataSource.getConnection();
    }

    @Override
    public void close() {
        if (embeddedPostgres != null) {
            try {
                embeddedPostgres.close();
            } catch (IOException e) {
                LOGGER.error("Could not shutdown Postgres server", e);
            }
        }
    }
}
