package org.jabref.logic.remote;

import java.io.IOException;
import java.io.InputStream;
import java.io.InvalidClassException;
import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;

import javafx.util.Pair;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Handles serialized communication between remote JabRef instances.
///
/// @implNote The first byte of every message identifies its type as a [RemoteMessage].
/// Every message is terminated with '\0'.
@NullMarked
public class Protocol implements AutoCloseable {
    public static final String IDENTIFIER = "jabref";

    static final int MAX_DESERIALIZATION_DEPTH = 5;
    static final int MAX_DESERIALIZATION_REFERENCES = 20_000;
    static final int MAX_DESERIALIZATION_ARRAY_LENGTH = 10_000;
    static final long MAX_DESERIALIZATION_BYTES = 10L * 1024 * 1024;

    private static final Logger LOGGER = LoggerFactory.getLogger(Protocol.class);

    private static final Set<Class<?>> ALLOWED_CLASSES = Set.of(
            RemoteMessage.class,
            Enum.class,
            String.class,
            String[].class
    );

    private final Socket socket;
    private final ObjectOutputStream out;
    private final ObjectInputStream in;

    public Protocol(Socket socket) throws IOException {
        this(socket, socket.getInputStream());
    }

    /// Creates a protocol using a previously inspected input stream.
    ///
    /// The remote listener uses this overload after checking whether the connection is a
    /// plain-text health check rather than a serialized remote-operation request.
    ///
    /// @param socket      the connection to communicate over; only its output stream is used
    /// @param inputStream the stream to read requests from — a wrapper around the socket's input stream that supports non-destructive probing, restored to the start of the request
    public Protocol(Socket socket, InputStream inputStream) throws IOException {
        this.socket = socket;
        this.out = new ObjectOutputStream(socket.getOutputStream());
        this.in = new ObjectInputStream(inputStream);
        this.in.setObjectInputFilter(createObjectInputFilter());
    }

    // [impl->req~jabref.remote.protocol-allowlist~1]
    private static ObjectInputFilter createObjectInputFilter() {
        return filterInfo -> {
            if (filterInfo.depth() > MAX_DESERIALIZATION_DEPTH
                    || filterInfo.references() > MAX_DESERIALIZATION_REFERENCES
                    || filterInfo.streamBytes() > MAX_DESERIALIZATION_BYTES
                    || filterInfo.arrayLength() > MAX_DESERIALIZATION_ARRAY_LENGTH) {
                return ObjectInputFilter.Status.REJECTED;
            }
            return Optional.ofNullable(filterInfo.serialClass())
                           .map(clazz -> ALLOWED_CLASSES.contains(clazz)
                                         ? ObjectInputFilter.Status.ALLOWED
                                         : ObjectInputFilter.Status.REJECTED)
                           .orElse(ObjectInputFilter.Status.UNDECIDED);
        };
    }

    public void sendMessage(RemoteMessage type) throws IOException {
        out.writeObject(type);
        out.writeObject(null);
        out.write('\0');
        out.flush();
    }

    public void sendMessage(RemoteMessage type, @Nullable Object argument) throws IOException {
        out.writeObject(type);

        // encode the commandline arguments to handle special characters (eg. spaces and Chinese characters)
        // related to issue #6487
        if (type == RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS) {
            if (!(argument instanceof String[] strings)) {
                throw new IOException("Argument for 'SEND_COMMAND_LINE_ARGUMENTS' is not of type String[]");
            }
            String[] encodedArgs = strings.clone();
            for (int i = 0; i < encodedArgs.length; i++) {
                encodedArgs[i] = URLEncoder.encode(encodedArgs[i], StandardCharsets.UTF_8);
            }
            out.writeObject(encodedArgs);
        } else {
            out.writeObject(argument);
        }

        out.write('\0');
        out.flush();
    }

    public Pair<RemoteMessage, @Nullable Object> receiveMessage() throws IOException {
        try {
            if (!(in.readObject() instanceof RemoteMessage type)) {
                throw new InvalidClassException("Expected RemoteMessage type");
            }
            Object argument = in.readObject();
            int endOfMessage = in.read();

            if (endOfMessage != '\0') {
                throw new IOException("Message didn't end on correct end of message identifier. Got " + endOfMessage);
            }

            // decode the received commandline arguments
            if (type == RemoteMessage.SEND_COMMAND_LINE_ARGUMENTS) {
                if (!(argument instanceof String[] args)) {
                    throw new InvalidClassException("Expected String[] argument for SEND_COMMAND_LINE_ARGUMENTS");
                }
                for (int i = 0; i < args.length; i++) {
                    String encodedArg = Optional.ofNullable(args[i])
                                                .orElseThrow(() -> new IOException("Command line argument must not be null"));
                    try {
                        args[i] = URLDecoder.decode(encodedArg, StandardCharsets.UTF_8);
                    } catch (IllegalArgumentException e) {
                        throw new IOException("Invalid encoded command line argument", e);
                    }
                }
            }

            return new Pair<>(type, argument);
        } catch (ClassNotFoundException e) {
            throw new IOException("Could not deserialize message", e);
        }
    }

    @Override
    public void close() {
        try {
            in.close();
        } catch (IOException e) {
            LOGGER.warn("Input stream not closed", e);
        }

        try {
            out.close();
        } catch (IOException e) {
            // On the server side, the socket is automatically closed, thus we don't need to close it here.
            // See org.jabref.logic.remote.server.RemoteListenerServer.run
            LOGGER.debug("Output stream not closed", e);
        }

        try {
            socket.close();
        } catch (IOException e) {
            // On the server side, the socket is automatically closed, thus we don't need to close it here.
            // See org.jabref.logic.remote.server.RemoteListenerServer.run
            LOGGER.debug("Socket not closed", e);
        }
    }
}
