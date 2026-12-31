package org.jabref.logic.shared;

import java.util.List;
import java.util.Optional;

import org.jabref.logic.shared.prefs.SharedDatabasePreferences;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class DBMSConnectionPropertiesTest {

    @Test
    void jdbcPropertiesOmitBlankUsername() {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder()
                .setUser(" ")
                .createDBMSConnectionProperties();

        assertNull(properties.asProperties().getProperty("user"));
    }

    @Test
    void connectionsAreKeptAlive() {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL)
                .setHost("localhost")
                .setPort(5432)
                .setDatabase("jabref")
                .setUser("user")
                .setPassword("password")
                .setUseSSL(false)
                .createDBMSConnectionProperties();

        // Issue #11211: without keepalives, NAT/firewall timeouts silently kill idle connections
        assertEquals("true", properties.asProperties().getProperty("tcpKeepAlive"));
    }

    @Test
    void halfDeadConnectionsFailFast() {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL)
                .setHost("localhost")
                .setPort(5432)
                .setDatabase("jabref")
                .setUser("user")
                .setPassword("password")
                .setUseSSL(false)
                .createDBMSConnectionProperties();

        assertEquals("10", properties.asProperties().getProperty("connectTimeout"));
        // Must stay above the notification listener's 12 s poll interval
        assertEquals("30", properties.asProperties().getProperty("socketTimeout"));
    }

    @Test
    void sslMeansEncryptionWithoutServerAuthentication() {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL)
                .setHost("localhost")
                .setPort(5432)
                .setDatabase("jabref")
                .setUser("user")
                .setPassword("password")
                .setUseSSL(true)
                .createDBMSConnectionProperties();

        // psql/libpq parity: managed providers use private CAs that strict validation rejects
        assertEquals("require", properties.asProperties().getProperty("sslmode"));
    }

    @Test
    void propertiesWithoutHostAreComparable() {
        DBMSConnectionProperties withoutHost = new DBMSConnectionPropertiesBuilder().setType(DBMSType.POSTGRESQL).createDBMSConnectionProperties();
        DBMSConnectionProperties withHost = new DBMSConnectionPropertiesBuilder().setType(DBMSType.POSTGRESQL).setHost("localhost").createDBMSConnectionProperties();

        assertEquals(withoutHost, new DBMSConnectionPropertiesBuilder().setType(DBMSType.POSTGRESQL).createDBMSConnectionProperties());
        assertNotEquals(withoutHost, withHost);
        assertNotEquals(withHost, withoutHost);
    }

    @ParameterizedTest
    @CsvSource({
            "false, localhost, '', 5432, true",
            "false, '', '', 5432, false",
            "false, localhost, '', 0, false",
            // The custom URL names the server, so the form fields may stay empty
            "true, '', jdbc:postgresql://localhost/jabref, 5432, true",
            "true, localhost, '', 5432, false"
    })
    void validityDependsOnTheServerAddressInUse(boolean expertMode, String host, String jdbcUrl, int port, boolean expected) {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL)
                .setHost(host)
                .setPort(port)
                .setExpertMode(expertMode)
                .setJdbcUrl(jdbcUrl)
                .createDBMSConnectionProperties();

        assertEquals(expected, properties.isValid());
    }

    @ParameterizedTest
    @CsvSource({
            "PostgreSQL, true",
            "MySQL, false",
            ", false"
    })
    void storedConnectionIsOnlyValidForASupportedType(String storedType, boolean expected) {
        SharedDatabasePreferences preferences = mock(SharedDatabasePreferences.class);
        when(preferences.getType()).thenReturn(Optional.ofNullable(storedType));
        when(preferences.getHost()).thenReturn(Optional.of("localhost"));
        when(preferences.getPort()).thenReturn(Optional.of("5432"));

        assertEquals(expected, new DBMSConnectionProperties(preferences).isValid());
    }

    @Test
    void missingStoredSettingsAreEmpty() {
        SharedDatabasePreferences preferences = mock(SharedDatabasePreferences.class);

        DBMSConnectionProperties properties = new DBMSConnectionProperties(preferences);

        assertEquals(
                List.of("", "", "", "", ""),
                List.of(properties.getHost(), properties.getDatabase(), properties.getUser(), properties.getPassword(), properties.getJdbcUrl()));
        assertFalse(properties.isValid());
    }

    @Test
    void hostsDifferingInCaseAreEqualAndHashAlike() {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder().setHost("Db.Example.org").createDBMSConnectionProperties();
        DBMSConnectionProperties otherProperties = new DBMSConnectionPropertiesBuilder().setHost("db.example.org").createDBMSConnectionProperties();

        assertEquals(properties, otherProperties);
        assertEquals(properties.hashCode(), otherProperties.hashCode());
    }

    /// `equalsIgnoreCase` would treat both hosts as equal, although their lower case forms used for the hash differ
    @Test
    void hostsWithDifferentLowerCaseFormsAreNotEqual() {
        DBMSConnectionProperties properties = new DBMSConnectionPropertiesBuilder().setHost("\u0131").createDBMSConnectionProperties();
        DBMSConnectionProperties otherProperties = new DBMSConnectionPropertiesBuilder().setHost("I").createDBMSConnectionProperties();

        assertNotEquals(properties, otherProperties);
    }

    @Test
    void sameDatabaseRegardlessOfEntryMode() {
        DBMSConnectionProperties fields = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL).setHost("Db.Example.org").setPort(5432).setDatabase("jabref").setUser("alice").setPassword("x")
                .createDBMSConnectionProperties();
        DBMSConnectionProperties url = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL).setHost("").setPort(5432).setDatabase("").setUser("alice").setPassword("y").setUseSSL(true)
                .setExpertMode(true).setJdbcUrl("jdbc:postgresql://db.example.org/jabref?sslmode=verify-full")
                .createDBMSConnectionProperties();
        DBMSConnectionProperties otherDatabase = new DBMSConnectionPropertiesBuilder()
                .setType(DBMSType.POSTGRESQL).setHost("db.example.org").setPort(5432).setDatabase("other").setUser("alice").setPassword("x")
                .createDBMSConnectionProperties();

        assertTrue(DBMSConnectionProperties.isSameDatabase(fields, url));
        assertFalse(DBMSConnectionProperties.isSameDatabase(fields, otherDatabase));
    }
}
