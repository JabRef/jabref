package org.jabref.logic.git;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.HexFormat;
import java.util.stream.Stream;

import org.apache.sshd.common.NamedResource;
import org.apache.sshd.common.config.keys.FilePasswordProvider;
import org.apache.sshd.common.config.keys.KeyUtils;
import org.apache.sshd.common.config.keys.loader.openssh.OpenSSHKeyPairResourceParser;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyEncryptionContext;
import org.apache.sshd.common.config.keys.writer.openssh.OpenSSHKeyPairResourceWriter;
import org.apache.sshd.common.session.SessionContext;
import org.apache.sshd.common.util.buffer.ByteArrayBuffer;
import org.eclipse.jgit.transport.SshSessionFactory;
import org.eclipse.jgit.transport.sshd.SshdSessionFactory;
import org.eclipse.jgit.transport.sshd.agent.ConnectorFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/// Guards the module-system wiring: jgit discovers its SSH backend via `ServiceLoader`, which silently yields nothing
/// (or a `ServiceConfigurationError`) if the synthesized module descriptors lack the `uses`/`provides` directives.
class SshSessionFactoryTest {

    private static final byte[] ED25519_PUBLIC_KEY = HexFormat.of().parseHex("d75a980182b10ab7d54bfed3c964073a0ee172f3daa62325af021a68f707511a");
    private static final String ED25519_PRIVATE_KEY = """
            -----BEGIN OPENSSH PRIVATE KEY-----
            b3BlbnNzaC1rZXktdjEAAAAABG5vbmUAAAAEbm9uZQAAAAAAAAABAAAAMwAAAAtzc2gtZW
            QyNTUxOQAAACDXWpgBgrEKt9VL/tPJZAc6DuFy89qmIyWvAhpo9wdRGgAAAIgSNFZ4EjRW
            eAAAAAtzc2gtZWQyNTUxOQAAACDXWpgBgrEKt9VL/tPJZAc6DuFy89qmIyWvAhpo9wdRGg
            AAAECdYbGd7/1aYLqESvSS7CzEREnFaXsyaRlwO6wDHK5/YNdamAGCsQq31Uv+08lkBzoO
            4XLz2qYjJa8CGmj3B1EaAAAAAAECAwQF
            -----END OPENSSH PRIVATE KEY-----
            """;

    @Test
    void ed25519AgentPublicKeyCanBeDecoded() throws IOException {
        ByteArrayBuffer buffer = new ByteArrayBuffer();
        buffer.putString("ssh-ed25519");
        buffer.putBytes(ED25519_PUBLIC_KEY);

        var publicKey = buffer.getRawPublicKey();

        assertEquals("ssh-ed25519", KeyUtils.getKeyType(publicKey));
        ByteArrayBuffer encoded = new ByteArrayBuffer();
        encoded.putRawPublicKey(publicKey);
        assertEquals("ssh-ed25519", encoded.getString());
        assertArrayEquals(ED25519_PUBLIC_KEY, encoded.getBytes());
    }

    @Test
    void ed25519OpenSshPrivateKeyCanBeLoaded() throws IOException, GeneralSecurityException {
        var keyPairs = OpenSSHKeyPairResourceParser.INSTANCE.loadKeyPairs(
                mock(SessionContext.class), NamedResource.ofName("id_ed25519"), FilePasswordProvider.EMPTY, ED25519_PRIVATE_KEY);

        assertEquals(1, keyPairs.size());
        var keyPair = keyPairs.iterator().next();
        assertEquals("ssh-ed25519", KeyUtils.getKeyType(keyPair.getPrivate()));
        ByteArrayBuffer encoded = new ByteArrayBuffer();
        encoded.putRawPublicKey(keyPair.getPublic());
        assertEquals("ssh-ed25519", encoded.getString());
        assertArrayEquals(ED25519_PUBLIC_KEY, encoded.getBytes());
    }

    private static Stream<Arguments> rsaAndEcdsaKeys() {
        return Stream.of(
                Arguments.of("RSA", 2048, "ssh-rsa", "SHA256withRSA"),
                Arguments.of("EC", 256, "ecdsa-sha2-nistp256", "SHA256withECDSA"),
                Arguments.of("EC", 384, "ecdsa-sha2-nistp384", "SHA384withECDSA"),
                Arguments.of("EC", 521, "ecdsa-sha2-nistp521", "SHA512withECDSA"));
    }

    @ParameterizedTest
    @MethodSource("rsaAndEcdsaKeys")
    void rsaAndEcdsaKeysCanBeDecodedAndLoaded(String algorithm, int keySize, String keyType, String signatureAlgorithm) throws IOException, GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(algorithm);
        generator.initialize(keySize);
        var original = generator.generateKeyPair();
        ByteArrayBuffer agent = new ByteArrayBuffer();
        agent.putRawPublicKey(original.getPublic());

        var decoded = agent.getRawPublicKey();

        assertEquals(keyType, KeyUtils.getKeyType(decoded));
        assertArrayEquals(original.getPublic().getEncoded(), decoded.getEncoded());

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        OpenSSHKeyPairResourceWriter.INSTANCE.writePrivateKey(original, "test", new OpenSSHKeyEncryptionContext(), output);
        var loaded = OpenSSHKeyPairResourceParser.INSTANCE.loadKeyPairs(
                mock(SessionContext.class), NamedResource.ofName("test-key"), FilePasswordProvider.EMPTY, output.toString(StandardCharsets.UTF_8));

        assertEquals(1, loaded.size());
        var keyPair = loaded.iterator().next();
        assertEquals(keyType, KeyUtils.getKeyType(keyPair.getPrivate()));
        assertArrayEquals(original.getPublic().getEncoded(), keyPair.getPublic().getEncoded());

        byte[] message = "SSH authentication test".getBytes(StandardCharsets.UTF_8);
        Signature signer = Signature.getInstance(signatureAlgorithm);
        signer.initSign(keyPair.getPrivate());
        signer.update(message);
        byte[] signature = signer.sign();
        signer.initVerify(decoded);
        signer.update(message);
        assertTrue(signer.verify(signature));
    }

    @Test
    void sshBackendIsDiscoverable() {
        assertInstanceOf(SshdSessionFactory.class, SshSessionFactory.getInstance());
    }

    @Test
    void sshAgentConnectorIsDiscoverable() {
        assertNotNull(ConnectorFactory.getDefault());
    }
}
