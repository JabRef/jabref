package org.jabref.gui.collab;

import org.jabref.logic.util.io.FileSnapshot;

import org.jspecify.annotations.NullMarked;

/// The current stage of comparing a library with its file.
///
/// [DatabaseChangeMonitor] stores one comparison state at a time. A save can suspend comparisons at any stage.
/// Running comparisons and pending reviews retain the file snapshot and undo history revision from the scan.
@NullMarked
sealed interface FileComparison {

    /// @return whether this state already accounts for the snapshot when deciding whether to start a new comparison
    boolean covers(FileSnapshot file);

    /// The next file event or save attempt has to compare the file.
    record Due() implements FileComparison {
        @Override
        public boolean covers(FileSnapshot file) {
            return false;
        }
    }

    /// The state of the file could not be confirmed. It is checked again shortly, even without a file event.
    /// Each instance identifies one recheck so a delayed callback cannot complete a later one.
    final class RecheckScheduled implements FileComparison {
        @Override
        public boolean covers(FileSnapshot file) {
            return false;
        }
    }

    /// @param historyRevision the undo history when the comparison started; the comparison may miss any later edit
    record Running(FileSnapshot file, long historyRevision) implements FileComparison {
        @Override
        public boolean covers(FileSnapshot other) {
            return file.equals(other);
        }
    }

    /// The file could not be compared. A file event tries again, but an autosave attempt must not parse the same version again.
    record Failed(FileSnapshot file) implements FileComparison {
        @Override
        public boolean covers(FileSnapshot other) {
            return file.equals(other);
        }
    }

    /// The differences were offered to the user, who has not decided yet.
    ///
    /// @param historyRevision see [Running]
    record ReviewPending(FileSnapshot file, long historyRevision) implements FileComparison {
        @Override
        public boolean covers(FileSnapshot other) {
            return file.equals(other);
        }
    }

    /// The file was loaded, saved, or accounted for by a comparison and any resulting review.
    record Settled(FileSnapshot file) implements FileComparison {
        @Override
        public boolean covers(FileSnapshot other) {
            return file.equals(other);
        }
    }

    /// The library was closed or saved to a different file. This is final.
    record Closed() implements FileComparison {
        @Override
        public boolean covers(FileSnapshot file) {
            return true;
        }
    }
}
