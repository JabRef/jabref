package org.jabref.model.database;

public class KeyCollisionException extends RuntimeException {

    private final String id;

    public KeyCollisionException(String msg, String id) {
        super(msg);
        this.id = id;
    }

    public String getId() {
        return id;
    }
}
