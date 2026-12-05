package org.jabref.logic.remote;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidClassException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.OutputStream;
import java.io.Serial;
import java.io.Serializable;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javafx.util.Pair;

import org.jabref.logic.remote.client.RemoteClient;
import org.jabref.logic.remote.server.RemoteListenerServerManager;
import org.jabref.logic.remote.server.RemoteMessageHandler;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class ProtocolTest {

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void acceptsValidMessagesWithExpectedTypes() throws IOException {
        byte[] serialized = serializeMessage(out -> {
            out.writeObject(RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS);
            out.writeObject(new String[] {"foo+bar", "%E6%B5%8B%E8%AF%95"});
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(serialized))) {
            Pair<RemoteMessage, Object> message = protocol.receiveMessage();
            assertEquals(RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS, message.getKey());
            String[] args = assertInstanceOf(String[].class, message.getValue());
            assertArrayEquals(new String[] {"foo bar", "测试"}, args);
        }
    }

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void acceptsPongAndNullArgumentMessages() throws IOException {
        byte[] pongBytes = serializeMessage(out -> {
            out.writeObject(RemoteMessage.PONG);
            out.writeObject(Protocol.IDENTIFIER);
            out.write('\0');
        });
        try (Protocol protocol = new Protocol(new StubSocket(pongBytes))) {
            Pair<RemoteMessage, Object> message = protocol.receiveMessage();
            assertEquals(RemoteMessage.PONG, message.getKey());
            assertEquals(Protocol.IDENTIFIER, message.getValue());
        }

        byte[] pingBytes = serializeMessage(out -> {
            out.writeObject(RemoteMessage.PING);
            out.writeObject(null);
            out.write('\0');
        });
        try (Protocol protocol = new Protocol(new StubSocket(pingBytes))) {
            Pair<RemoteMessage, Object> message = protocol.receiveMessage();
            assertEquals(RemoteMessage.PING, message.getKey());
            assertNull(message.getValue());
        }
    }

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void rejectsDisallowedClassBeforeReadObjectRuns() throws IOException {
        AtomicBoolean readObjectInvoked = new AtomicBoolean(false);
        ReadObjectSentinel.invoked = readObjectInvoked;
        byte[] payload = serializeMessage(out -> {
            out.writeObject(new ReadObjectSentinel());
            out.writeObject(null);
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
        assertFalse(readObjectInvoked.get());
    }

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void rejectsDisallowedArgumentClass() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.PING);
            out.writeObject(new HashMap<String, String>());
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void rejectsOtherEnumTypes() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(Thread.State.RUNNABLE);
            out.writeObject(null);
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void rejectsNestedStringArrays() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.PING);
            out.writeObject(new String[][] {{"nested"}});
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    // [utest->req~jabref.remote.protocol-allowlist~1]
    @Test
    void rejectsOversizedStringArray() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS);
            out.writeObject(new String[Protocol.MAX_DESERIALIZATION_ARRAY_LENGTH + 1]);
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    @Test
    void rejectsNonRemoteMessageTypeWithoutClassCastException() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject("not-a-message");
            out.writeObject(null);
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    @Test
    void rejectsNullMessageTypeWithoutNullPointerException() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(null);
            out.writeObject(null);
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    @Test
    void rejectsCommandLineArgumentsWithWrongArgumentType() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS);
            out.writeObject("not-an-array");
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(InvalidClassException.class, protocol::receiveMessage);
        }
    }

    @Test
    void rejectsCommandLineArgumentsContainingNullElement() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS);
            out.writeObject(new String[] {"valid", null});
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(IOException.class, protocol::receiveMessage);
        }
    }

    @Test
    void rejectsCommandLineArgumentsWithMalformedPercentEncoding() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS);
            out.writeObject(new String[] {"%ZZ"});
            out.write('\0');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(IOException.class, protocol::receiveMessage);
        }
    }

    @Test
    void rejectsMissingEndOfMessageTerminator() throws IOException {
        byte[] payload = serializeMessage(out -> {
            out.writeObject(RemoteMessage.PING);
            out.writeObject(null);
            out.write('X');
        });

        try (Protocol protocol = new Protocol(new StubSocket(payload))) {
            assertThrows(IOException.class, protocol::receiveMessage);
        }
    }

    @Test
    @ResourceLock("remote")
    void serverSurvivesRejectedPayloadAndContinuesServing() throws IOException {
        int port;
        try (ServerSocket socket = new ServerSocket(0, 1, RemotePreferences.getIpAddress())) {
            port = socket.getLocalPort();
        }
        RemoteMessageHandler handler = mock(RemoteMessageHandler.class);

        try (RemoteListenerServerManager server = new RemoteListenerServerManager()) {
            server.openAndStart(handler, port);

            byte[] rejectedPayload = serializeMessage(out -> {
                out.writeObject(new HashMap<String, String>());
                out.writeObject(null);
                out.write('\0');
            });
            try (Socket clientSocket = new Socket(RemotePreferences.getIpAddress(), port);
                 OutputStream out = clientSocket.getOutputStream();
                 InputStream in = clientSocket.getInputStream()) {
                out.write(rejectedPayload);
                out.flush();
                // Wait for the server to reject the payload and close the connection
                in.readAllBytes();
            }

            try (Socket abruptSocket = new Socket(RemotePreferences.getIpAddress(), port)) {
                abruptSocket.setSoLinger(true, 0);
            }

            RemoteClient client = new RemoteClient(port);
            assertTrue(client.ping());
            String[] args = new String[] {"sample.bib"};
            assertTrue(client.sendCommandLineArguments(args));
            verify(handler).handleCommandLineArguments(args);
        }
    }

    private static byte[] serializeMessage(SerializerAction action) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(baos)) {
            action.write(out);
            out.flush();
        }
        return baos.toByteArray();
    }

    @FunctionalInterface
    private interface SerializerAction {
        void write(ObjectOutputStream out) throws IOException;
    }

    private static final class StubSocket extends Socket {
        private final InputStream inputStream;
        private final OutputStream outputStream = new ByteArrayOutputStream();

        private StubSocket(byte[] bytes) {
            this.inputStream = new ByteArrayInputStream(bytes);
        }

        @Override
        public InputStream getInputStream() {
            return inputStream;
        }

        @Override
        public OutputStream getOutputStream() {
            return outputStream;
        }
    }

    private static final class ReadObjectSentinel implements Serializable {
        @Serial
        private static final long serialVersionUID = 1L;
        private static AtomicBoolean invoked = new AtomicBoolean(false);

        @Serial
        private void readObject(ObjectInputStream in) throws IOException, ClassNotFoundException {
            invoked.set(true);
            in.defaultReadObject();
        }
    }
}
