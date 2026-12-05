package org.jabref.gui.maintable;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import javafx.application.Platform;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.scene.control.TableView;
import javafx.scene.control.skin.VirtualFlow;

import org.jabref.model.entry.BibEntry;

import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.Subscription;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

// [impl->req~entry-editor.reveal-edited-entry~1]
@NullMarked
class EditedEntryVisibility {
    private final TableView<BibEntryTableViewModel> table;
    private final AtomicReference<@Nullable BibEntry> editedEntry = new AtomicReference<>();
    private final ChangeListener<Boolean> focusListener;
    private final Subscription editorShowingSubscription;
    private boolean revealScheduled;
    private boolean disposed;

    EditedEntryVisibility(TableView<BibEntryTableViewModel> table, ObservableValue<Boolean> editorShowing) {
        this.table = table;
        focusListener = (_, _, focused) -> {
            if (focused) {
                revealLater();
            }
        };
        table.focusedProperty().addListener(focusListener);
        editorShowingSubscription = EasyBind.subscribe(editorShowing, showing -> {
            if (!showing) {
                revealLater();
            }
        });
    }

    void markEdited(BibEntry entry) {
        editedEntry.set(entry);
    }

    private void revealLater() {
        if (revealScheduled || Optional.ofNullable(editedEntry.get()).isEmpty()) {
            return;
        }
        revealScheduled = true;
        // Row updates are queued during the edit; reveal after they and the focus-changing click have been handled.
        Platform.runLater(() -> {
            revealScheduled = false;
            if (!disposed) {
                revealEditedEntry();
            }
        });
    }

    private void revealEditedEntry() {
        Optional.ofNullable(editedEntry.getAndSet(null)).ifPresent(entry ->
                Optional.ofNullable(table.getSelectionModel().getSelectedItem())
                        .filter(selected -> selected.getEntry() == entry)
                        .ifPresent(_ -> Optional.ofNullable((VirtualFlow<?>) table.lookup(".virtual-flow"))
                                                .ifPresent(flow -> flow.scrollTo(table.getSelectionModel().getSelectedIndex()))));
    }

    void dispose() {
        disposed = true;
        table.focusedProperty().removeListener(focusListener);
        editorShowingSubscription.unsubscribe();
        editedEntry.set(null);
    }
}
