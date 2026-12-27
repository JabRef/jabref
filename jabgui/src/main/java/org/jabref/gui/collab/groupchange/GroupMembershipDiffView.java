package org.jabref.gui.collab.groupchange;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.jabref.gui.mergeentries.threewaymerge.diffhighlighter.DiffTextArea;
import org.jabref.logic.bibtex.comparator.GroupMembershipDiff;
import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.groups.GroupTreeNode;

import com.github.difflib.DiffUtils;
import com.github.difflib.patch.DeltaType;
import jfx.incubator.scene.control.richtext.model.StyleAttributeMap;
import org.jspecify.annotations.NullMarked;

@NullMarked
final class GroupMembershipDiffView {
    private record Row(
            Optional<GroupMembershipDiff> saved,
            Optional<GroupMembershipDiff> backup,
            boolean moved) {

        int lines(boolean original, boolean showEntries) {
            return (original ? saved : backup).map(diff -> {
                if (!showEntries) {
                    return 1;
                }
                return original
                       ? 1 + diff.removed().size() + diff.removedFromLibrary().size()
                       : 1 + diff.added().size() + diff.addedToLibrary().size();
            }).orElse(0);
        }
    }

    private final List<Row> rows = new ArrayList<>();

    GroupMembershipDiffView(List<GroupMembershipDiff> memberships,
                            Optional<GroupTreeNode> original,
                            Optional<GroupTreeNode> backup) {
        Map<List<String>, GroupMembershipDiff> groups = new HashMap<>();
        memberships.forEach(diff -> groups.put(diff.path(), diff));

        var before = original.stream()
                             .flatMap(GroupTreeNode::iterateOverTree)
                             .map(GroupMembershipDiff::pathOf)
                             .toList();
        var after = backup.stream()
                          .flatMap(GroupTreeNode::iterateOverTree)
                          .map(GroupMembershipDiff::pathOf)
                          .toList();

        for (var delta : DiffUtils.diff(before, after, true).getDeltas()) {
            var left = delta.getSource().getLines();
            var right = delta.getTarget().getLines();
            for (int i = 0; i < Math.max(left.size(), right.size()); i++) {
                rows.add(new Row(
                        i < left.size()
                        ? Optional.ofNullable(groups.get(left.get(i)))
                        : Optional.empty(),
                        i < right.size()
                        ? Optional.ofNullable(groups.get(right.get(i)))
                        : Optional.empty(),
                        delta.getType() != DeltaType.EQUAL));
            }
        }
    }

    // [impl->req~jabgui.backup.group-membership~1]
    void render(DiffTextArea area, boolean original, boolean showEntries) {
        StringBuilder text = new StringBuilder();
        Styles styles = new Styles();
        for (Row row : rows) {
            var current = original ? row.saved() : row.backup();
            int padding = row.lines(!original, showEntries)
                    - row.lines(original, showEntries);
            if (current.isEmpty()) {
                if (padding > 0) {
                    text.repeat("\n", padding);
                    styles.add(List.of(), padding);
                }
                continue;
            }

            var diff = current.orElseThrow();
            var path = diff.path();
            String indent = "|  ".repeat(path.size() - 1);
            var count = original ? diff.originalCount() : diff.newCount();
            String name = count.isPresent()
                          ? Localization.lang("%0 (%1)", path.getLast(), Integer.toString(count.orElseThrow()))
                          : path.getLast();
            List<String> style = switch (diff.change()) {
                case ADDED ->
                        List.of("addition");
                case CHANGED ->
                        List.of("updated");
                case REMOVED ->
                        List.of("deletion");
                case UNCHANGED ->
                        row.moved() ? List.of("updated") : List.of();
            };
            text.append(indent).append(name).append('\n');
            styles.add(List.of(), indent.length()).add(style, name.length()).add(List.of(), 1);
            if (showEntries) {
                if (original) {
                    diff.removed().forEach(entry -> appendEntry(text, styles, indent, Localization.lang("Removed from group: %0", nameOf(entry)), "deletion"));
                    diff.removedFromLibrary().forEach(entry -> appendEntry(text, styles, indent, Localization.lang("Removed from library: %0", nameOf(entry)), "deletion"));
                } else {
                    diff.added().forEach(entry -> appendEntry(text, styles, indent, Localization.lang("Added to group: %0", nameOf(entry)), "addition"));
                    diff.addedToLibrary().forEach(entry -> appendEntry(text, styles, indent, Localization.lang("Added to library: %0", nameOf(entry)), "addition"));
                }
            }
            if (padding > 0) {
                text.repeat("\n", padding);
                styles.add(List.of(), padding);
            }
        }
        area.setText(text.toString());
        styles.apply(area);
    }

    private static String nameOf(BibEntry entry) {
        return entry.getCitationKey().or(entry::getTitle).orElseGet(() -> Localization.lang("Untitled"));
    }

    private static void appendEntry(StringBuilder text, Styles styles, String indent, String line, String style) {
        text.append(indent).append("   ").append(line).append('\n');
        styles.add(List.of(), indent.length() + 3).add(List.of(style), line.length()).add(List.of(), 1);
    }

    private record Span(int start, int length, StyleAttributeMap style) {
    }

    static final class Styles {
        private final List<Span> spans = new ArrayList<>();
        private int offset;

        Styles add(Collection<String> classes, int length) {
            if (!classes.isEmpty() && length > 0) {
                var style = switch (classes.iterator().next()) {
                    case "addition" ->
                            DiffTextArea.ADDITION;
                    case "deletion" ->
                            StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_1, true);
                    case "updated" ->
                            StyleAttributeMap.of(StyleAttributeMap.TEXT_HIGHLIGHT_2, true);
                    default ->
                            throw new IllegalArgumentException("Unknown style: " + classes);
                };
                spans.add(new Span(offset, length, style));
            }
            offset += length;
            return this;
        }

        void apply(DiffTextArea area) {
            spans.forEach(span -> area.highlight(span.start(), span.start() + span.length(), span.style()));
        }
    }
}
