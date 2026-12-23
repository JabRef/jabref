package org.jabref.gui.util;

import java.util.concurrent.CountDownLatch;

import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.transformation.TransformationList;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// Passes the changes of a list on to its listeners on the JavaFX thread, whichever thread made them.
///
/// A change made on another thread blocks that thread until the listeners are done. They read the elements from the
/// source list itself, not from a copy. If the source could change further in the meantime, the positions in the change
/// would no longer match its content.
///
/// **Do not add elements to a synchronized source list from another thread: this deadlocks.** The entries of a
/// [org.jabref.model.database.BibDatabase] are such a list.
///
/// 1. The adding thread holds the lock of the source list while the list notifies its listeners, and waits here for the
///    JavaFX thread.
/// 2. On the JavaFX thread, a listener such as the mapped list of the main table reads the added element, which needs
///    the same lock.
///
/// Add entries to an open library on the JavaFX thread instead, for example in `BackgroundTask.onSuccess`.
/// See <https://github.com/JabRef/jabref/issues/18202>.
class UiThreadList<T> extends TransformationList<T, T> {
    private static final Logger LOGGER = LoggerFactory.getLogger(UiThreadList.class);

    public UiThreadList(ObservableList<? extends T> source) {
        super(source);
    }

    @Override
    protected void sourceChanged(ListChangeListener.Change<? extends T> change) {
        if (Platform.isFxApplicationThread()) {
            fireChange(change);
        } else {
            CountDownLatch latch = new CountDownLatch(1);
            Platform.runLater(() -> {
                fireChange(change);
                latch.countDown();
            });

            try {
                latch.await();
            } catch (InterruptedException e) {
                LOGGER.error("Error while running on JavaFX thread", e);
            }
        }
    }

    @Override
    public int getSourceIndex(int index) {
        return index;
    }

    @Override
    public int getViewIndex(int index) {
        return index;
    }

    @Override
    public T get(int index) {
        return getSource().get(index);
    }

    @Override
    public int size() {
        return getSource().size();
    }
}
