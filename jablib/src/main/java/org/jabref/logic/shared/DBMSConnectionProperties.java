package org.jabref.logic.shared;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;

import org.jabref.logic.shared.prefs.SharedDatabasePreferences;

/// Keeps all essential data for establishing a new connection to a DBMS using [DBMSConnection].
public class DBMSConnectionProperties implements DatabaseConnectionProperties {

    private final DBMSType type;
    // Connections stored by older versions may belong to a DBMS that JabRef no longer supports
    private final boolean typeSupported;
    private final String host;
    private final int port;
    private final String database;
    private final String user;
    private final String password;
    private final boolean allowPublicKeyRetrieval;
    private final boolean useSSL;
    private final String jdbcUrl;
    private final boolean expertMode;

    /// Gets all required data from [SharedDatabasePreferences]. Missing texts are empty, see [#isValid].
    public DBMSConnectionProperties(SharedDatabasePreferences prefs) {
        Optional<DBMSType> storedType = prefs.getType().flatMap(DBMSType::fromString);
        this.type = storedType.orElse(DBMSType.POSTGRESQL);
        this.typeSupported = storedType.isPresent();

        this.host = prefs.getHost().orElse("");
        this.port = prefs.getPort().map(Integer::parseInt).orElse(0);
        this.database = prefs.getName().orElse("");
        this.jdbcUrl = prefs.getJdbcUrl().orElse("");

        this.expertMode = prefs.isUseExpertMode();
        this.useSSL = prefs.isUseSSL();
        this.allowPublicKeyRetrieval = false;

        this.user = prefs.getUser().orElse("");
        this.password = prefs.getPassword().orElse("");
    }

    DBMSConnectionProperties(DBMSType type, String host, int port, String database, String user,
                             String password, boolean useSSL, boolean allowPublicKeyRetrieval,
                             String jdbcUrl, boolean expertMode) {
        this.type = type;
        this.typeSupported = true;
        this.host = host;
        this.port = port;
        this.database = database;
        this.user = user;
        this.password = password;
        this.useSSL = useSSL;
        this.allowPublicKeyRetrieval = allowPublicKeyRetrieval;
        this.jdbcUrl = jdbcUrl;
        this.expertMode = expertMode;
    }

    @Override
    public DBMSType getType() {
        return type;
    }

    @Override
    public String getHost() {
        return host;
    }

    @Override
    public int getPort() {
        return port;
    }

    @Override
    public String getDatabase() {
        return database;
    }

    @Override
    public String getUser() {
        return user;
    }

    @Override
    public String getPassword() {
        return password;
    }

    @Override
    public boolean isUseSSL() {
        return useSSL;
    }

    @Override
    public boolean isAllowPublicKeyRetrieval() {
        return allowPublicKeyRetrieval;
    }

    @Override
    public String getJdbcUrl() {
        return jdbcUrl;
    }

    @Override
    public boolean isUseExpertMode() {
        return expertMode;
    }

    public String getUrl() {
        return type.getUrl(host, port, database);
    }

    /// Whether both point at the same data: same DBMS, server, and database - regardless of whether the connection
    /// was entered as form fields or as a JDBC URL, and of password or SSL settings. [#equals(Object)] tells those apart.
    public static boolean isSameDatabase(DatabaseConnectionProperties first, DatabaseConnectionProperties second) {
        return SharedDatabaseIdentity.from(first).equals(SharedDatabaseIdentity.from(second));
    }

    /// Returns username, password and ssl as Properties Object
    ///
    /// @return Properties with values for user, password and ssl
    public Properties asProperties() {
        Properties props = new Properties();
        if (!user.isBlank()) {
            props.setProperty("user", user);
        }
        props.setProperty("password", password);
        // Without keepalives, NAT/firewall timeouts silently kill idle connections
        // (issue #11211: connection lost after ~2h)
        props.setProperty("tcpKeepAlive", Boolean.toString(true));
        // Fail fast on half-dead connections instead of blocking a thread indefinitely.
        // The socket timeout has to stay above the notification listener's 12 s poll.
        props.setProperty("connectTimeout", "10");
        props.setProperty("socketTimeout", "30");
        // Every connection - the notification listener's as well as one to a database another
        // client set up - has to resolve the unqualified table names (see DBMSProcessor.setUp)
        props.setProperty("currentSchema", "jabref");
        if (useSSL) {
            // Encrypt without authenticating the server - the same default as psql/libpq.
            // Managed PostgreSQL providers use private CAs, which strict validation would
            // reject out of the box. For strict validation, use the expert-mode JDBC URL with
            // sslmode=verify-full, or sslfactory=org.postgresql.ssl.DefaultJavaSSLFactory to
            // validate against the certificates configured in JabRef's preferences.
            props.setProperty("sslmode", "require");
        }
        if (allowPublicKeyRetrieval) {
            props.setProperty("allowPublicKeyRetrieval", Boolean.toString(true));
        }
        return props;
    }

    /// Compares all properties except the password.
    @Override
    public boolean equals(Object obj) {
        if (this == obj) {
            return true;
        }

        if (!(obj instanceof DBMSConnectionProperties properties)) {
            return false;
        }
        return Objects.equals(type, properties.type)
                && typeSupported == properties.typeSupported
                && host.toLowerCase(Locale.ROOT).equals(properties.getHost().toLowerCase(Locale.ROOT))
                && Objects.equals(port, properties.getPort())
                && Objects.equals(database, properties.getDatabase())
                && Objects.equals(user, properties.getUser())
                && Objects.equals(useSSL, properties.isUseSSL())
                && Objects.equals(allowPublicKeyRetrieval, properties.isAllowPublicKeyRetrieval())
                && Objects.equals(jdbcUrl, properties.getJdbcUrl())
                && Objects.equals(expertMode, properties.isUseExpertMode());
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, typeSupported, host.toLowerCase(Locale.ROOT), port, database, user, useSSL, allowPublicKeyRetrieval, jdbcUrl, expertMode);
    }

    /// Database and user may be empty: a connection URL can leave them to the driver's defaults.
    @Override
    public boolean isValid() {
        return typeSupported
                && port > 0
                && !(expertMode ? jdbcUrl : host).isBlank();
    }
}
