package org.jabref.logic.shared;

import java.util.Locale;

// [impl->req~shared-database.single-tab~1]
public record SharedDatabaseIdentity(DBMSType type, String host, int port, String database) {
    public static SharedDatabaseIdentity from(DatabaseConnectionProperties properties) {
        if (properties.isUseExpertMode()) {
            return DBMSConnectionUrl.parse(properties.getJdbcUrl())
                                    .map(url -> new SharedDatabaseIdentity(url.type(), url.host().toLowerCase(Locale.ROOT), url.port(), url.database()))
                                    .orElseGet(() -> fromFields(properties));
        }
        return fromFields(properties);
    }

    private static SharedDatabaseIdentity fromFields(DatabaseConnectionProperties properties) {
        return new SharedDatabaseIdentity(properties.getType(), properties.getHost().toLowerCase(Locale.ROOT), properties.getPort(), properties.getDatabase());
    }
}
