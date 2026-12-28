package org.jabref.model.undo;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.jabref.model.FieldChange;

/// Collects the changes of one user action so they undo as one step.
///
/// Usually obtained from [org.jabref.logic.undo.UndoManager#addEdit], which owns the recorder's
/// lifetime and pushes what it collected. Constructing one directly is for the commands that
/// cannot use a block: those that collect on a background thread and push on the JavaFX
/// thread, or that abandon the operation part-way through. Those hand
/// [org.jabref.logic.undo.UndoManager#addEdit] the result of [#toChangeSet] themselves.
///
/// The overloads taking [FieldChange] exist because that is what the model already returns
/// from `setField`, `putKeywords`, `setCitationKey` and friends, so recording a change is a
/// matter of handing the return value over rather than restating it.
public final class CompoundEdit {

    private final String name;
    private final List<BibChange> changes = new ArrayList<>();
    private final List<ApplyResult.Failure> failures = new ArrayList<>();

    /// @param name what the user did, as they would recognise it — see [ChangeSet]. It travels
    ///             unchanged into the set that [#toChangeSet] builds, so whatever is passed here
    ///             is what a reader eventually sees.
    public CompoundEdit(String name) {
        this.name = name;
    }

    public void addEdit(BibChange change) {
        changes.add(change);
    }

    /// Performs `change` and records it in this step, the recorder's counterpart to
    /// [org.jabref.logic.undo.UndoManager#applyEdit]. As there, the difference from
    /// [#addEdit(BibChange)] is only who performs the change.
    ///
    /// No lock, unlike the manager's method: a recorder belongs to the thread running its block,
    /// and nothing it collects is reachable from another thread until the block ends.
    ///
    /// @return what was applied, and what was not — see [BibChange#apply]
    public ApplyResult applyEdit(BibChange change) {
        ApplyResult result = change.apply();
        failures.addAll(result.failures());
        // Only what happened: see the same rule in the journal's applyEdit.
        if (result.complete() || (change instanceof ChangeSet)) {
            addEdit(change);
        }
        return result;
    }

    /// What could not be applied by any [#applyEdit] of this step. Lets the owner of the step find out about a
    /// refused change without every command in between having to pass the result on.
    public ApplyResult applyResult() {
        return new ApplyResult(failures);
    }

    /// Lets callers detect whether a specific operation in a batch registered a failure by comparing
    /// the count before and after the operation.
    ///
    /// @return the number of failures recorded in this edit so far
    public int getFailureCount() {
        return failures.size();
    }

    /// Records a field change if one happened. An empty [Optional] means the model rejected
    /// the write or the value was unchanged, and nothing is recorded.
    public void addEdit(Optional<FieldChange> change) {
        change.ifPresent(this::addEdit);
    }

    public void addEdit(FieldChange change) {
        changes.add(new UndoableFieldChange(change));
    }

    /// Folds another recorder in as a nested change, so one user action stays one undo step
    /// even when a command delegates its collecting.
    public void addEdit(CompoundEdit nested) {
        failures.addAll(nested.failures);
        if (nested.hasEdits()) {
            changes.add(nested.toChangeSet());
        }
    }

    public void addAll(Collection<FieldChange> fieldChanges) {
        fieldChanges.forEach(this::addEdit);
    }

    public boolean hasEdits() {
        return !changes.isEmpty();
    }

    public ChangeSet toChangeSet() {
        return new ChangeSet(name, changes);
    }
}
