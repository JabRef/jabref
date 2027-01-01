package org.jabref.model.ai.chatting;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ChatMessageTest {

    @Test
    void errorMessageWithoutExceptionMessageNamesTheException() {
        assertEquals("java.lang.IllegalStateException", ChatMessage.errorMessage(new IllegalStateException()).content());
    }
}
