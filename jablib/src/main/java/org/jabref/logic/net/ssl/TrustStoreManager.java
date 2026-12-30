package org.jabref.logic.net.ssl;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// @implNote SSL certificates are installed at [TrustStoreManager#configureTrustStore(Path)]
public class TrustStoreManager {

    private static final Logger LOGGER = LoggerFactory.getLogger(TrustStoreManager.class);
    private static final String STORE_PASSWORD = "changeit";

    private final Path storePath;

    private final KeyStore store;

    public TrustStoreManager(Path storePath) {
        this.storePath = storePath;
        createTruststoreFileIfNotExist(storePath);
        store = createEmptyKeyStore();
        try (InputStream inputStream = Files.newInputStream(storePath)) {
            store.load(inputStream, STORE_PASSWORD.toCharArray());
        } catch (CertificateException | IOException | NoSuchAlgorithmException e) {
            LOGGER.warn("Error while loading trust store from: {}", storePath.toAbsolutePath(), e);
        }
    }

    private static KeyStore createEmptyKeyStore() {
        try {
            return KeyStore.getInstance(KeyStore.getDefaultType());
        } catch (KeyStoreException e) {
            throw new AssertionError("The JVM does not support its own default key store type", e);
        }
    }

    public void addCertificate(String alias, Path certPath) {
        try {
            CertificateFactory certificateFactory = CertificateFactory.getInstance("X509");
            store.setCertificateEntry(alias, certificateFactory.generateCertificate(Files.newInputStream(certPath)));
        } catch (KeyStoreException | CertificateException | IOException e) {
            LOGGER.warn("Error while adding a new certificate to the truststore: {}", alias, e);
        }
    }

    public void deleteCertificate(String alias) {
        try {
            store.deleteEntry(alias);
        } catch (KeyStoreException e) {
            LOGGER.warn("Error while deleting certificate entry with alias: {}", alias, e);
        }
    }

    public boolean certificateExists(String alias) {
        try {
            return store.isCertificateEntry(alias);
        } catch (KeyStoreException e) {
            LOGGER.warn("Error while checking certificate existence: {}", alias, e);
        }
        return false;
    }

    public List<String> aliases() {
        try {
            return Collections.list(store.aliases());
        } catch (KeyStoreException e) {
            LOGGER.warn("Error while reading aliases", e);
        }
        return List.of();
    }

    public int certsCount() {
        try {
            return store.size();
        } catch (KeyStoreException e) {
            LOGGER.warn("Can't count certificates", e);
        }
        return 0;
    }

    public void flush() {
        try {
            store.store(Files.newOutputStream(storePath), STORE_PASSWORD.toCharArray());
        } catch (KeyStoreException | IOException | NoSuchAlgorithmException | CertificateException e) {
            LOGGER.warn("Error while flushing trust store", e);
        }
    }

    /// Custom certificates are certificates with alias that ends with `[custom]`
    private Boolean isCustomCertificate(String alias) {
        return alias.endsWith("[custom]");
    }

    /// Deletes all custom certificates, Custom certificates are certificates with alias that ends with `[custom]`
    public void clearCustomCertificates() {
        aliases().stream().filter(this::isCustomCertificate).forEach(this::deleteCertificate);
        flush();
    }

    public List<SSLCertificate> getCustomCertificates() {
        return aliases().stream()
                        .filter(this::isCustomCertificate)
                        .map(this::getCertificate)
                        .flatMap(Optional::stream)
                        .map(SSLCertificate::fromX509)
                        .flatMap(Optional::stream)
                        .collect(Collectors.toList());
    }

    public Optional<X509Certificate> getCertificate(String alias) {
        try {
            return Optional.ofNullable((X509Certificate) store.getCertificate(alias));
        } catch (KeyStoreException e) {
            LOGGER.warn("Error while getting certificate of alias: {}", alias, e);
        }
        return Optional.empty();
    }

    /// This method checks to see if the truststore is present in `storePath`,
    /// and if it isn't, it copies the default JDK truststore to the specified location.
    /// If it already exists (e.g. carried over from a previous JabRef installation),
    /// any certificates newly bundled with this version but missing from the existing
    /// file are merged in, so upgrading users pick up new roots like HARICA TLS ECC Root CA 2021.
    ///
    /// @param storePath path of the truststore
    public static void createTruststoreFileIfNotExist(Path storePath) {
        try {
            LOGGER.debug("Trust store path: {}", storePath.toAbsolutePath());
            if (Files.notExists(storePath)) {
                Files.createDirectories(storePath.getParent());
                try (InputStream inputStream = TrustStoreManager.class.getResourceAsStream("/ssl/truststore.jks")) {
                    Files.copy(inputStream, storePath);
                }
            } else {
                mergeMissingBundledCertificates(storePath);
            }

            try {
                configureTrustStore(storePath);
            } catch (KeyManagementException | NoSuchAlgorithmException | KeyStoreException | CertificateException e) {
                LOGGER.error("Error configuring trust store {}", storePath, e);
            }
        } catch (IOException e) {
            LOGGER.warn("Bad truststore path", e);
        }
    }

    /// Adds any certificate present in the bundled `/ssl/truststore.jks` resource but missing
    /// from the truststore at `storePath` (e.g. a root added in a newer JabRef release),
    /// so upgrading an existing installation still picks up new roots.
    private static void mergeMissingBundledCertificates(Path storePath) {
        try {
            KeyStore bundledStore = KeyStore.getInstance(KeyStore.getDefaultType());
            try (InputStream bundledStream = TrustStoreManager.class.getResourceAsStream("/ssl/truststore.jks")) {
                bundledStore.load(bundledStream, STORE_PASSWORD.toCharArray());
            }

            KeyStore userStore = KeyStore.getInstance(KeyStore.getDefaultType());
            try (InputStream userStream = Files.newInputStream(storePath)) {
                userStore.load(userStream, STORE_PASSWORD.toCharArray());
            }

            boolean changed = false;
            for (String alias : Collections.list(bundledStore.aliases())) {
                if (!userStore.containsAlias(alias)) {
                    userStore.setCertificateEntry(alias, bundledStore.getCertificate(alias));
                    changed = true;
                }
            }

            if (changed) {
                try (OutputStream outputStream = Files.newOutputStream(storePath)) {
                    userStore.store(outputStream, STORE_PASSWORD.toCharArray());
                }
            }
        } catch (CertificateException | NoSuchAlgorithmException | KeyStoreException | IOException e) {
            LOGGER.warn("Error while merging bundled certificates into existing truststore: {}", storePath, e);
        }
    }

    /// @implNote based on https://stackoverflow.com/a/62586564/3450689
    private static void configureTrustStore(Path myStorePath) throws NoSuchAlgorithmException, KeyManagementException, KeyStoreException,
            CertificateException, IOException {
        X509TrustManager jreTrustManager = getJreTrustManager();
        X509TrustManager myTrustManager = getJabRefTrustManager(myStorePath);

        X509TrustManager mergedTrustManager = createMergedTrustManager(jreTrustManager, myTrustManager);
        setSystemTrustManager(mergedTrustManager);
    }

    private static X509TrustManager getJreTrustManager() throws NoSuchAlgorithmException, KeyStoreException {
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init((KeyStore) null); // null selects the default trust store of the JRE
        return findX509TrustManager(factory);
    }

    private static X509TrustManager getJabRefTrustManager(Path myStorePath) throws KeyStoreException, IOException,
            NoSuchAlgorithmException, CertificateException {
        // Adapt to load your keystore
        try (InputStream myKeys = Files.newInputStream(myStorePath)) {
            KeyStore myTrustStore = KeyStore.getInstance("jks");
            myTrustStore.load(myKeys, STORE_PASSWORD.toCharArray());

            TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(myTrustStore);
            return findX509TrustManager(factory);
        }
    }

    private static X509TrustManager findX509TrustManager(TrustManagerFactory factory) throws NoSuchAlgorithmException {
        for (TrustManager tm : factory.getTrustManagers()) {
            if (tm instanceof X509TrustManager manager) {
                return manager;
            }
        }
        throw new NoSuchAlgorithmException("No X.509 trust manager available for " + factory.getAlgorithm());
    }

    private static X509TrustManager createMergedTrustManager(X509TrustManager jreTrustManager,
                                                             X509TrustManager customTrustManager) {
        return new X509TrustManager() {
            @Override
            public X509Certificate[] getAcceptedIssuers() {
                // If you're planning to use client-cert auth,
                // merge results from "defaultTm" and "myTm".
                return jreTrustManager.getAcceptedIssuers();
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                try {
                    customTrustManager.checkServerTrusted(chain, authType);
                } catch (CertificateException _) {
                    // This will throw another CertificateException if this fails too.
                    jreTrustManager.checkServerTrusted(chain, authType);
                }
            }

            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
                // If you're planning to use client-cert auth,
                // do the same as checking the server.
                jreTrustManager.checkClientTrusted(chain, authType);
            }
        };
    }

    private static void setSystemTrustManager(X509TrustManager mergedTrustManager)
            throws NoSuchAlgorithmException, KeyManagementException {
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(null, new TrustManager[] {mergedTrustManager}, null);

        // You don't have to set this as the default context,
        // it depends on the library you're using.
        SSLContext.setDefault(sslContext);
        HttpsURLConnection.setDefaultSSLSocketFactory(sslContext.getSocketFactory());
    }
}
