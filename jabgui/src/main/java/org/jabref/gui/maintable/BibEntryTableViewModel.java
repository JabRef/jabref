package org.jabref.gui.maintable;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javafx.application.Platform;
import javafx.beans.Observable;
import javafx.beans.binding.Binding;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.ObjectBinding;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.StringProperty;
import javafx.beans.value.ObservableValue;

import org.jabref.gui.search.MatchCategory;
import org.jabref.gui.specialfields.SpecialFieldValueViewModel;
import org.jabref.gui.util.uithreadaware.UiThreadBinding;
import org.jabref.logic.bibtex.FieldWriter;
import org.jabref.logic.importer.util.FileFieldParser;
import org.jabref.model.database.BibDatabaseContext;
import org.jabref.model.entry.Author;
import org.jabref.model.entry.AuthorList;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.LinkedFile;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldProperty;
import org.jabref.model.entry.field.OrFields;
import org.jabref.model.entry.field.SpecialField;
import org.jabref.model.entry.field.StandardField;
import org.jabref.model.groups.AbstractGroup;
import org.jabref.model.groups.GroupTreeNode;

import com.tobiasdiez.easybind.EasyBind;
import com.tobiasdiez.easybind.EasyBinding;
import com.tobiasdiez.easybind.optional.OptionalBinding;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

public class BibEntryTableViewModel {
    @NullMarked
    public record NameValue(String display, Optional<Map.Entry<Field, String>> resolved, AuthorList sortNames, boolean externallyResolved) {
        public String source() {
            return resolved.map(Map.Entry::getValue).orElse("");
        }

        @Override
        public String toString() {
            return display;
        }
    }

    private final BibEntry entry;
    private final ObservableValue<MainTableFieldValueFormatter> fieldValueFormatter;
    @Nullable private Map<OrFields, ObservableValue<String>> fieldValues;
    @Nullable private Map<OrFields, ObjectBinding<NameValue>> nameValues;
    @Nullable private Map<SpecialField, OptionalBinding<SpecialFieldValueViewModel>> specialFieldValues;
    private final BibDatabaseContext bibDatabaseContext;
    private boolean hasFullTextResults;
    private boolean isMatchedBySearch = true;
    private boolean isVisibleBySearch = true;
    private boolean isMatchedByGroup = true;
    private boolean isVisibleByGroup = true;
    private final ObjectProperty<MatchCategory> matchCategory = new SimpleObjectProperty<>(MatchCategory.MATCHING_SEARCH_AND_GROUPS);
    private final List<Consumer<BibEntryTableViewModel>> valuesListeners = new CopyOnWriteArrayList<>();
    private EasyBinding<List<LinkedFile>> linkedFiles;
    private EasyBinding<Map<Field, String>> linkedIdentifiers;
    private Binding<List<AbstractGroup>> matchedGroups;
    private Observable[] fieldValueDependencies;
    private SimpleIntegerProperty fieldValueRevision;

    public BibEntryTableViewModel(BibEntry entry, BibDatabaseContext bibDatabaseContext, ObservableValue<MainTableFieldValueFormatter> fieldValueFormatter) {
        this.entry = entry;
        this.bibDatabaseContext = bibDatabaseContext;
        this.fieldValueFormatter = fieldValueFormatter;
    }

    private static EasyBinding<Map<Field, String>> createLinkedIdentifiersBinding(BibEntry entry) {
        return EasyBind.combine(
                entry.getFieldBinding(StandardField.URL),
                entry.getFieldBinding(StandardField.DOI),
                entry.getFieldBinding(StandardField.URI),
                entry.getFieldBinding(StandardField.EPRINT),
                entry.getFieldBinding(StandardField.ISBN),
                (url, doi, uri, eprint, isbn) -> {
                    Map<Field, String> identifiers = new HashMap<>();
                    url.ifPresent(value -> identifiers.put(StandardField.URL, value));
                    doi.ifPresent(value -> identifiers.put(StandardField.DOI, value));
                    uri.ifPresent(value -> identifiers.put(StandardField.URI, value));
                    eprint.ifPresent(value -> identifiers.put(StandardField.EPRINT, value));
                    isbn.ifPresent(value -> identifiers.put(StandardField.ISBN, value));
                    return identifiers;
                });
    }

    public BibEntry getEntry() {
        return entry;
    }

    private static Binding<List<AbstractGroup>> createMatchedGroupsBinding(BibDatabaseContext database, BibEntry entry) {
        return new UiThreadBinding<>(EasyBind.combine(entry.getFieldBinding(StandardField.GROUPS), database.getMetaData().groupsBinding(),
                (_, _) ->
                        database.getMetaData().getGroups().map(groupTreeNode ->
                                        groupTreeNode.getMatchingGroups(entry).stream()
                                                     .map(GroupTreeNode::getGroup)
                                                     .filter(Predicate.not(Predicate.isEqual(groupTreeNode.getGroup())))
                                                     .collect(Collectors.toList()))
                                .orElse(List.of())));
    }

    public OptionalBinding<String> getField(Field field) {
        return entry.getFieldBinding(field);
    }

    public ObservableValue<List<LinkedFile>> getLinkedFiles() {
        if (linkedFiles == null) {
            linkedFiles = getField(StandardField.FILE).mapOpt(FileFieldParser::parse).orElseOpt(List.of());
        }
        return linkedFiles;
    }

    public ObservableValue<Map<Field, String>> getLinkedIdentifiers() {
        if (linkedIdentifiers == null) {
            linkedIdentifiers = createLinkedIdentifiersBinding(entry);
        }
        return linkedIdentifiers;
    }

    public ObservableValue<List<AbstractGroup>> getMatchedGroups() {
        if (matchedGroups == null) {
            matchedGroups = createMatchedGroupsBinding(bibDatabaseContext, entry);
        }
        return matchedGroups;
    }

    public ObservableValue<Optional<SpecialFieldValueViewModel>> getSpecialField(SpecialField field) {
        OptionalBinding<SpecialFieldValueViewModel> value = getSpecialFieldValues().get(field);
        // Fetch possibly updated value from BibEntry entry
        Optional<String> currentValue = this.entry.getField(field);
        if (value != null) {
            if (currentValue.isEmpty() && value.getValue().isEmpty()) {
                OptionalBinding<SpecialFieldValueViewModel> zeroValue = getField(field).flatMapOpt(_ -> field.parseValue("CLEAR_RANK").map(SpecialFieldValueViewModel::new));
                getSpecialFieldValues().put(field, zeroValue);
                return zeroValue;
            } else if (value.getValue().isEmpty() || !value.getValue().get().getValue().getFieldValue().equals(currentValue)) {
                // specialFieldValues value and BibEntry value differ => Set specialFieldValues value to BibEntry value
                value = getField(field).flatMapOpt(fieldValue -> field.parseValue(fieldValue).map(SpecialFieldValueViewModel::new));
                getSpecialFieldValues().put(field, value);
                return value;
            }
        } else {
            value = getField(field).flatMapOpt(fieldValue -> field.parseValue(fieldValue).map(SpecialFieldValueViewModel::new));
            getSpecialFieldValues().put(field, value);
        }
        return value;
    }

    void addValuesListener(Consumer<BibEntryTableViewModel> listener) {
        valuesListeners.add(listener);
    }

    void removeValuesListener(Consumer<BibEntryTableViewModel> listener) {
        valuesListeners.remove(listener);
    }

    private <T extends Observable> T reportChanges(T value) {
        value.addListener(_ -> valuesListeners.forEach(listener -> listener.accept(this)));
        return value;
    }

    public ObservableValue<String> getFields(OrFields fields) {
        ObservableValue<String> value = getFieldValues().get(fields);
        if (value != null) {
            return value;
        }

        value = reportChanges(Bindings.createStringBinding(() ->
                        fieldValueFormatter.getValue().formatFieldsValues(fields, entry),
                getFieldValueDependencies()));
        getFieldValues().put(fields, value);
        return value;
    }

    public ObservableValue<NameValue> getNameFields(OrFields fields) {
        assert Platform.isFxApplicationThread();
        if (nameValues == null) {
            nameValues = new HashMap<>();
        }
        ObjectBinding<NameValue> binding = nameValues.computeIfAbsent(fields, key -> reportChanges(Bindings.createObjectBinding(
                () -> createNameValue(key), getFieldValueDependencies())));
        // An inherited value or macro may have changed without invalidating the row.
        // Refresh the display and sort value together when the table requests the cell.
        if (binding.isValid()) {
            NameValue value = binding.get();
            if (value.externallyResolved() && !value.resolved().equals(resolveNameField(fields))) {
                binding.invalidate();
            }
        }
        return binding;
    }

    private NameValue createNameValue(OrFields fields) {
        String display = fieldValueFormatter.getValue().formatFieldsValues(fields, entry);
        Optional<Map.Entry<Field, String>> resolved = resolveNameField(fields);
        // A fallback title uses its entire display text as the primary collation component,
        // so comparisons between names and titles use one consistent ordering.
        AuthorList sortNames = resolved.map(value -> value.getKey().getProperties().contains(FieldProperty.PERSON_NAMES)
                                                     ? AuthorList.parse(value.getValue()).latexFree()
                                                     : AuthorList.of(new Author("", "", "", display, "")))
                                       .orElseGet(AuthorList::of);
        boolean externallyResolved = entry.hasField(StandardField.XDATA) || entry.hasField(StandardField.CROSSREF)
                || fields.getFields().stream().map(entry::getFieldOrAlias).flatMap(Optional::stream)
                         .anyMatch(value -> value.indexOf(FieldWriter.BIBTEX_STRING_START_END_SYMBOL) >= 0);
        return new NameValue(display, resolved, sortNames, externallyResolved);
    }

    private Optional<Map.Entry<Field, String>> resolveNameField(OrFields fields) {
        for (Field field : fields.getFields()) {
            Optional<String> value = entry.getResolvedFieldOrAlias(field, bibDatabaseContext.getDatabase());
            if (value.isPresent()) {
                return value.map(source -> Map.entry(field, source));
            }
        }
        return Optional.empty();
    }

    private Map<OrFields, ObservableValue<String>> getFieldValues() {
        assert Platform.isFxApplicationThread();
        if (fieldValues == null) {
            fieldValues = new HashMap<>();
        }
        return fieldValues;
    }

    private Map<SpecialField, OptionalBinding<SpecialFieldValueViewModel>> getSpecialFieldValues() {
        assert Platform.isFxApplicationThread();
        if (specialFieldValues == null) {
            specialFieldValues = new HashMap<>();
        }
        return specialFieldValues;
    }

    /// Cache the dependency array so each field binding can reuse it instead of rebuilding the same observable list.
    private Observable[] getFieldValueDependencies() {
        if (fieldValueDependencies == null) {
            Observable[] entryObservables = entry.getObservables();
            fieldValueDependencies = Arrays.copyOf(entryObservables, entryObservables.length + 2);
            fieldValueDependencies[entryObservables.length] = fieldValueFormatter;
            fieldValueRevision = new SimpleIntegerProperty();
            fieldValueDependencies[entryObservables.length + 1] = fieldValueRevision;
        }
        return fieldValueDependencies;
    }

    /// Refreshes cached field bindings when another entry supplying an inherited value has been removed.
    void invalidateFieldValues() {
        if (fieldValueRevision != null) {
            fieldValueRevision.set(fieldValueRevision.get() + 1);
        }
    }

    public StringProperty bibDatabasePathProperty() {
        return new ReadOnlyStringWrapper(bibDatabaseContext.getDatabasePath().map(Path::toString).orElse(""));
    }

    public BibDatabaseContext getBibDatabaseContext() {
        return bibDatabaseContext;
    }

    public boolean hasFullTextResults() {
        return hasFullTextResults;
    }

    public void setHasFullTextResults(boolean hasFullTextResults) {
        this.hasFullTextResults = hasFullTextResults;
    }

    public boolean isMatchedBySearch() {
        return isMatchedBySearch;
    }

    public void setMatchedBySearch(boolean isMatchedBySearch) {
        this.isMatchedBySearch = isMatchedBySearch;
    }

    public boolean isVisibleBySearch() {
        return isVisibleBySearch;
    }

    public void setVisibleBySearch(boolean isVisibleBySearch) {
        this.isVisibleBySearch = isVisibleBySearch;
    }

    public boolean isMatchedByGroup() {
        return isMatchedByGroup;
    }

    public void setMatchedByGroup(boolean isMatchedByGroup) {
        this.isMatchedByGroup = isMatchedByGroup;
    }

    public boolean isVisibleByGroup() {
        return isVisibleByGroup;
    }

    public void setVisibleByGroup(boolean isVisibleByGroup) {
        this.isVisibleByGroup = isVisibleByGroup;
    }

    public ObjectProperty<MatchCategory> matchCategory() {
        return matchCategory;
    }

    public boolean isVisible() {
        return isVisibleBySearch && isVisibleByGroup;
    }

    public void updateMatchCategory() {
        MatchCategory category = MatchCategory.NOT_MATCHING_SEARCH_AND_GROUPS;

        if (isMatchedBySearch && isMatchedByGroup) {
            category = MatchCategory.MATCHING_SEARCH_AND_GROUPS;
        } else if (isMatchedBySearch) {
            category = MatchCategory.MATCHING_SEARCH_NOT_GROUPS;
        } else if (isMatchedByGroup) {
            category = MatchCategory.MATCHING_GROUPS_NOT_SEARCH;
        }

        matchCategory.set(category);
    }
}
