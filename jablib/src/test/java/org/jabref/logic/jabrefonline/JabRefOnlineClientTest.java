package org.jabref.logic.jabrefonline;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.entry.types.StandardEntryType;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JabRefOnlineClientTest {

    private static final String ID = "tz4a98xxat96iws9zmbrgj3a";
    private static final String OTHER_ID = "pfh0haxfpzowht3oi213cqos";

    private FakeJabRefOnline server;
    private JabRefOnlineClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new FakeJabRefOnline();
        client = new JabRefOnlineClient(server.getApi());
        client.login(FakeJabRefOnline.EMAIL, FakeJabRefOnline.PASSWORD);
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private static BibEntry honey() {
        return new BibEntry(StandardEntryType.Book)
                .withCitationKey("honey")
                .withField(StandardField.TITLE, "Honey")
                .withField(StandardField.PUBLISHER, "Beehive Press");
    }

    @Test
    void addedDocumentIsOfferedAsChange() throws IOException {
        assertEquals(Optional.of(new OnlineDocument(ID, 1, honey())), client.add(ID, honey()));

        assertEquals(List.of(new OnlineDocument(ID, 1, honey())), client.getChanges(null).documents());
    }

    @Test
    void addingAgainIsRefused() throws IOException {
        client.add(ID, honey());

        assertEquals(Optional.empty(), client.add(ID, honey()));
    }

    @Test
    void changesAfterCheckpointAreOnlyTheNewerOnes() throws IOException {
        client.add(ID, honey());
        client.add(OTHER_ID, honey());
        Instant checkpoint = client.getChanges(null).checkpoint();
        BibEntry moreHoney = honey().withField(StandardField.TITLE, "More honey");

        client.update(ID, 1, moreHoney);

        OnlineChanges changes = client.getChanges(checkpoint);
        assertEquals(List.of(new OnlineDocument(ID, 2, moreHoney)), changes.documents());
        assertEquals(List.of(), client.getChanges(changes.checkpoint()).documents());
    }

    @Test
    void updateBasedOnOutdatedRevisionIsRefused() throws IOException {
        client.add(ID, honey());
        client.update(ID, 1, honey().withField(StandardField.TITLE, "More honey"));

        assertEquals(Optional.empty(), client.update(ID, 1, honey().withField(StandardField.TITLE, "Less honey")));
    }

    @Test
    void deletionIsOfferedAsChangeWithoutEntry() throws IOException {
        client.add(ID, honey());

        assertEquals(Optional.of(new OnlineDocument(ID, 2, null)), client.delete(ID, 1));

        assertEquals(List.of(new OnlineDocument(ID, 2, null)), client.getChanges(null).documents());
    }

    @Test
    void deletionBasedOnOutdatedRevisionIsRefused() throws IOException {
        client.add(ID, honey());
        client.update(ID, 1, honey().withField(StandardField.TITLE, "More honey"));

        assertEquals(Optional.empty(), client.delete(ID, 1));
    }

    @Test
    void updateOfDeletedDocumentIsRefused() throws IOException {
        client.add(ID, honey());
        client.delete(ID, 1);

        assertEquals(Optional.empty(), client.update(ID, 2, honey()));
    }

    @Test
    void changesAreReadPageByPage() throws IOException {
        List<OnlineDocument> added = new ArrayList<>();
        for (int i = 0; i < ((2 * JabRefOnlineClient.PAGE_SIZE) + 1); i++) {
            added.add(client.add("document%020d".formatted(i), honey().withField(StandardField.NUMBER, String.valueOf(i))).orElseThrow());
        }

        OnlineChanges changes = client.getChanges(null);

        assertEquals(added, changes.documents());
        assertEquals(3, server.getChangesRequests());
        assertEquals(List.of(), client.getChanges(changes.checkpoint()).documents());
    }

    @Test
    void sessionIsContinuedWithItsCookie() throws IOException {
        client.add(ID, honey());

        JabRefOnlineClient continued = new JabRefOnlineClient(server.getApi(), client.getSessionCookie().orElseThrow());

        assertEquals(List.of(new OnlineDocument(ID, 1, honey())), continued.getChanges(null).documents());
    }

    @Test
    void logoutEndsTheSession() throws IOException {
        String sessionCookie = client.getSessionCookie().orElseThrow();

        client.logout();

        assertEquals(Optional.empty(), client.getSessionCookie());
        assertThrows(NotLoggedInException.class, () -> new JabRefOnlineClient(server.getApi(), sessionCookie).getChanges(null));
    }

    @Test
    void wrongPasswordIsRefused() {
        IOException refusal = assertThrows(IOException.class, () -> new JabRefOnlineClient(server.getApi()).login(FakeJabRefOnline.EMAIL, "chocolate"));
        assertEquals("Wrong email or password", refusal.getMessage());
    }

    @Test
    void changesNeedLogin() {
        assertThrows(NotLoggedInException.class, () -> new JabRefOnlineClient(server.getApi()).getChanges(null));
    }

    @Test
    void addingNeedsLogin() {
        assertThrows(NotLoggedInException.class, () -> new JabRefOnlineClient(server.getApi()).add(ID, honey()));
    }
}
