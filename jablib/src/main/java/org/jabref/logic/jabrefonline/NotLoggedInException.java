package org.jabref.logic.jabrefonline;

import java.io.IOException;

import org.jspecify.annotations.NullMarked;

/// JabRef Online does not know who asks: nobody logged in, or the session ended.
@NullMarked
public class NotLoggedInException extends IOException {
    public NotLoggedInException() {
        super("Not logged in to JabRef Online");
    }
}
