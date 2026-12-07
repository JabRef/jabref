package org.jabref.gui.preferences.preview;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import javafx.beans.property.BooleanProperty;
import javafx.beans.property.IntegerProperty;
import javafx.beans.property.ListProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.scene.control.MultipleSelectionModel;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DragEvent;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;

import org.jabref.gui.DialogService;
import org.jabref.gui.DragAndDropDataFormats;
import org.jabref.gui.StateManager;
import org.jabref.gui.preferences.PreferenceTabViewModel;
import org.jabref.gui.preview.PreviewPreferences;
import org.jabref.gui.util.CustomLocalDragboard;
import org.jabref.gui.util.NoSelectionModel;
import org.jabref.logic.citationstyle.CSLStyleLoader;
import org.jabref.logic.journals.JournalAbbreviationRepository;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.layout.LayoutFormatterPreferences;
import org.jabref.logic.preview.BstPreviewLayout;
import org.jabref.logic.preview.CitationStylePreviewLayout;
import org.jabref.logic.preview.CustomizedPreviewStyle;
import org.jabref.logic.preview.PreviewLayout;
import org.jabref.logic.preview.TextBasedPreviewLayout;
import org.jabref.logic.util.BackgroundTask;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.BibEntryTypesManager;

import com.airhacks.afterburner.injection.Injector;
import de.saxsys.mvvmfx.utils.validation.FunctionBasedValidator;
import de.saxsys.mvvmfx.utils.validation.ValidationMessage;
import de.saxsys.mvvmfx.utils.validation.ValidationStatus;
import de.saxsys.mvvmfx.utils.validation.Validator;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class is Preferences -> Entry Preview tab model
///
/// [PreviewTab] is the controller of Entry Preview tab
///
/// @see PreviewTab
public class PreviewTabViewModel implements PreferenceTabViewModel {

    private static final Logger LOGGER = LoggerFactory.getLogger(PreviewTabViewModel.class);
    private static final Pattern XML_TAG_PATTERN = Pattern.compile("(?<ELEMENT>(</?\\h*)(\\w+)([^<>]*)(\\h*/?>))"
            + "|(?<COMMENT><!--[^<>]+-->)");
    private static final Pattern XML_ATTRIBUTES_PATTERN = Pattern.compile("(\\w+\\h*)(=)(\\h*\"[^\"]+\")");

    private static final Comparator<PreviewLayout> BY_DISPLAY_NAME =
            Comparator.comparing(PreviewLayout::getDisplayName, String.CASE_INSENSITIVE_ORDER);

    private final BooleanProperty showAsExtraTabProperty = new SimpleBooleanProperty(false);
    private final BooleanProperty showPreviewInEntryTableTooltip = new SimpleBooleanProperty(false);
    private final IntegerProperty tooltipDuration = new SimpleIntegerProperty();

    private final BooleanProperty shouldDownloadCovers = new SimpleBooleanProperty();

    private final ObjectProperty<PreviewLayout> lastRoutedLayoutProperty = new SimpleObjectProperty<>();
    private final ListProperty<PreviewLayout> cslListProperty = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final ListProperty<PreviewLayout> customizedListProperty = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final ListProperty<PreviewLayout> bstListProperty = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final ObjectProperty<MultipleSelectionModel<PreviewLayout>> availableSelectionModelProperty = new SimpleObjectProperty<>(new NoSelectionModel<>());
    private final FilteredList<PreviewLayout> filteredCslLayouts = new FilteredList<>(this.cslListProperty());
    private final FilteredList<PreviewLayout> filteredCustomizedLayouts = new FilteredList<>(this.customizedListProperty());
    private final FilteredList<PreviewLayout> filteredBstLayouts = new FilteredList<>(this.bstListProperty);
    private final ListProperty<PreviewLayout> chosenListProperty = new SimpleListProperty<>(FXCollections.observableArrayList());
    private final ObjectProperty<MultipleSelectionModel<PreviewLayout>> chosenSelectionModelProperty = new SimpleObjectProperty<>(new NoSelectionModel<>());

    private final ListProperty<Path> bstStylesPaths = new SimpleListProperty<>(FXCollections.observableArrayList());

    private final BooleanProperty selectedIsEditableProperty = new SimpleBooleanProperty(false);
    private final ObjectProperty<PreviewLayout> selectedLayoutProperty = new SimpleObjectProperty<>();
    private final StringProperty sourceTextProperty = new SimpleStringProperty("");
    private final StringProperty newCustomizedStyleNameProperty = new SimpleStringProperty("");

    private final DialogService dialogService;
    private final JournalAbbreviationRepository abbreviationRepository;
    private final PreviewPreferences previewPreferences;
    private final LayoutFormatterPreferences layoutFormatterPreferences;
    private final TaskExecutor taskExecutor;

    private final Validator chosenListValidator;

    private final CustomLocalDragboard localDragboard;
    private ListProperty<PreviewLayout> dragSourceList = null;
    private ObjectProperty<MultipleSelectionModel<PreviewLayout>> dragSourceSelectionModel = null;

    public PreviewTabViewModel(DialogService dialogService,
                               PreviewPreferences previewPreferences,
                               LayoutFormatterPreferences layoutFormatterPreferences,
                               TaskExecutor taskExecutor,
                               StateManager stateManager,
                               JournalAbbreviationRepository abbreviationRepository) {
        this.dialogService = dialogService;
        this.previewPreferences = previewPreferences;
        this.layoutFormatterPreferences = layoutFormatterPreferences;
        this.taskExecutor = taskExecutor;
        this.localDragboard = stateManager.getLocalDragboard();
        this.abbreviationRepository = abbreviationRepository;

        sourceTextProperty.addListener((_, _, _) -> {
            if (selectedLayoutProperty.getValue() instanceof TextBasedPreviewLayout layout) {
                layout.setText(sourceTextProperty.getValue());
            }
        });

        chosenListValidator = new FunctionBasedValidator<>(
                chosenListProperty,
                _ -> !chosenListProperty.getValue().isEmpty(),
                ValidationMessage.error("%s > %s %n %n %s".formatted(
                                Localization.lang("Entry preview"),
                                Localization.lang("Selected"),
                                Localization.lang("Selected layouts cannot be empty")
                        )
                )
        );
    }

    @Override
    public void setValues() {
        showAsExtraTabProperty.set(previewPreferences.shouldShowPreviewAsExtraTab());
        showPreviewInEntryTableTooltip.set(previewPreferences.shouldShowPreviewEntryTableTooltip());
        tooltipDuration.set(previewPreferences.getTooltipDuration());
        chosenListProperty().getValue().clear();
        chosenListProperty.getValue().addAll(previewPreferences.getLayoutCycle());

        cslListProperty.clear();
        customizedListProperty.clear();
        bstListProperty.clear();
        Set<String> chosenCustomizedIds = chosenOfType(TextBasedPreviewLayout.class, TextBasedPreviewLayout::getId);
        previewPreferences.getCustomizedPreviewStyles().stream()
                          .filter(stored -> !chosenCustomizedIds.contains(stored.id()))
                          .map(stored -> TextBasedPreviewLayout.fromStyle(stored, layoutFormatterPreferences, abbreviationRepository))
                          .forEach(customizedListProperty::add);

        BibEntryTypesManager entryTypesManager = Injector.instantiateModelOrService(BibEntryTypesManager.class);

        Set<String> chosenCslNames = chosenOfType(CitationStylePreviewLayout.class, CitationStylePreviewLayout::getName);
        BackgroundTask.wrap(CSLStyleLoader::getStyles)
                      .onSuccess(styles -> styles.stream()
                                                 .map(style -> new CitationStylePreviewLayout(style, entryTypesManager))
                                                 .filter(style -> !chosenCslNames.contains(style.getName()))
                                                 .sorted(Comparator.comparing(PreviewLayout::getName))
                                                 .forEach(cslListProperty::add))
                      .onFailure(ex -> {
                          LOGGER.error("Something went wrong while adding the discovered CitationStyles to the list.", ex);
                          dialogService.showErrorDialogAndWait(Localization.lang("Error adding discovered CitationStyles"), ex);
                      })
                      .executeWith(taskExecutor);

        // BST styles already in the chosen list are not listed as available again
        bstStylesPaths.clear();
        bstStylesPaths.addAll(previewPreferences.getBstPreviewLayoutPaths());
        Set<Path> chosenBstStylesPaths = chosenOfType(BstPreviewLayout.class, BstPreviewLayout::getFilePath);
        bstStylesPaths.stream()
                      .filter(path -> !chosenBstStylesPaths.contains(path))
                      .map(BstPreviewLayout::new)
                      .forEach(bstListProperty::add);
        bstListProperty.sort(BY_DISPLAY_NAME);

        shouldDownloadCovers.setValue(previewPreferences.shouldDownloadCovers());
    }

    public void setPreviewLayout(@Nullable PreviewLayout selectedLayout) {
        Optional.ofNullable(selectedLayout).ifPresentOrElse(this::applySelectedLayout, this::clearSelectedLayout);
    }

    private void applySelectedLayout(PreviewLayout selectedLayout) {
        try {
            selectedLayoutProperty.setValue(selectedLayout);
        } catch (StringIndexOutOfBoundsException exception) {
            LOGGER.warn("Parsing error.", exception);
            dialogService.showErrorDialogAndWait(
                    Localization.lang("Parsing error"),
                    Localization.lang("Parsing error") + ": " + Localization.lang("illegal backslash expression"), exception);
        }

        boolean isEditingAllowed = selectedLayout instanceof TextBasedPreviewLayout;
        setContentForPreview(selectedLayout.getText(), isEditingAllowed);
    }

    private void clearSelectedLayout() {
        selectedIsEditableProperty.setValue(false);
        selectedLayoutProperty.setValue(null);
    }

    private void setContentForPreview(String text, boolean editable) {
        sourceTextProperty.setValue(text);
        selectedIsEditableProperty.setValue(editable);
    }

    public void refreshPreview() {
        Optional.ofNullable(selectedLayoutProperty.getValue())
                .ifPresentOrElse(this::applySelectedLayout, this::clearSelectedLayout);
    }

    /// Store the changes of preference-preview settings.
    // [impl->feat~entry-preview.persist-custom-style~1]
    @Override
    public void storeSettings() {
        if (chosenListProperty.isEmpty()) {
            PreviewLayout defaultLayout = customizedListProperty.stream()
                                                                .filter(TextBasedPreviewLayout.class::isInstance)
                                                                .findFirst()
                                                                .orElseGet(() -> TextBasedPreviewLayout.fromStyle(
                                                                        CustomizedPreviewStyle.createDefault(),
                                                                        layoutFormatterPreferences,
                                                                        abbreviationRepository));
            chosenListProperty.add(defaultLayout);
        }

        List<CustomizedPreviewStyle> toStore = Stream.concat(customizedListProperty.stream(), chosenListProperty.stream())
                                                     .filter(TextBasedPreviewLayout.class::isInstance)
                                                     .map(TextBasedPreviewLayout.class::cast)
                                                     .distinct()
                                                     .map(TextBasedPreviewLayout::toStyle)
                                                     .toList();
        previewPreferences.getCustomizedPreviewStyles().setAll(toStore);

        previewPreferences.getLayoutCycle().clear();
        previewPreferences.getLayoutCycle().addAll(chosenListProperty);
        previewPreferences.setShowPreviewAsExtraTab(showAsExtraTabProperty.getValue());
        previewPreferences.setShowPreviewEntryTableTooltip(showPreviewInEntryTableTooltip.getValue());
        previewPreferences.tooltipDurationProperty().set(tooltipDuration.get());
        previewPreferences.setBstPreviewLayoutPaths(bstStylesPaths);

        if (!chosenSelectionModelProperty.getValue().getSelectedItems().isEmpty()) {
            previewPreferences.setLayoutCyclePosition(chosenListProperty.getValue().indexOf(
                    chosenSelectionModelProperty.getValue().getSelectedItems().getFirst()));
        }

        previewPreferences.setShouldDownloadCovers(shouldDownloadCovers.getValue());
    }

    public ValidationStatus chosenListValidationStatus() {
        return chosenListValidator.getValidationStatus();
    }

    @Override
    public boolean validateSettings() {
        ValidationStatus validationStatus = chosenListValidationStatus();
        if (!validationStatus.isValid()) {
            if (validationStatus.getHighestMessage().isPresent()) {
                validationStatus.getHighestMessage().ifPresent(message ->
                        dialogService.showErrorDialogAndWait(message.getMessage()));
            }
            return false;
        }
        return true;
    }

    public void addToChosen() {
        List<PreviewLayout> selected = new ArrayList<>(availableSelectionModelProperty.getValue().getSelectedItems());
        availableSelectionModelProperty.getValue().clearSelection();
        for (PreviewLayout previewLayout : selected) {
            destinationFor(previewLayout).remove(previewLayout);
        }
        chosenListProperty.addAll(selected);

        if (!selected.isEmpty()) {
            lastRoutedLayoutProperty.setValue(selected.getLast());
        }
    }

    public void removeFromChosen() {
        List<PreviewLayout> selected = new ArrayList<>(chosenSelectionModelProperty.getValue().getSelectedItems());
        chosenSelectionModelProperty.getValue().clearSelection();
        chosenListProperty.removeAll(selected);
        returnToAvailable(selected);
    }

    /// Puts layouts leaving 'Selected' back into the available list matching their type and sorts it.
    private void returnToAvailable(List<PreviewLayout> layouts) {
        for (PreviewLayout layout : layouts) {
            ListProperty<PreviewLayout> destination = destinationFor(layout);
            if (!destination.contains(layout)) {
                destination.add(layout);
            }
            lastRoutedLayoutProperty.setValue(layout);
        }
        sortAvailableLists();
    }

    public void selectedInChosenUp() {
        if (chosenSelectionModelProperty.getValue().isEmpty()) {
            return;
        }

        List<Integer> selected = new ArrayList<>(chosenSelectionModelProperty.getValue().getSelectedIndices());
        List<Integer> newIndices = new ArrayList<>();
        chosenSelectionModelProperty.getValue().clearSelection();

        for (int oldIndex : selected) {
            boolean alreadyTaken = newIndices.contains(oldIndex - 1);
            int newIndex = (oldIndex > 0) && !alreadyTaken ? oldIndex - 1 : oldIndex;
            chosenListProperty.add(newIndex, chosenListProperty.remove(oldIndex));
            newIndices.add(newIndex);
        }

        newIndices.forEach(index -> chosenSelectionModelProperty.getValue().select(index));
        chosenSelectionModelProperty.getValue().select(newIndices.getFirst());
        refreshPreview();
    }

    public void selectedInChosenDown() {
        if (chosenSelectionModelProperty.getValue().isEmpty()) {
            return;
        }

        List<Integer> selected = new ArrayList<>(chosenSelectionModelProperty.getValue().getSelectedIndices());
        List<Integer> newIndices = new ArrayList<>();
        chosenSelectionModelProperty.getValue().clearSelection();

        for (int i = selected.size() - 1; i >= 0; i--) {
            int oldIndex = selected.get(i);
            boolean alreadyTaken = newIndices.contains(oldIndex + 1);
            int newIndex = (oldIndex < (chosenListProperty.size() - 1)) && !alreadyTaken ? oldIndex + 1 : oldIndex;
            chosenListProperty.add(newIndex, chosenListProperty.remove(oldIndex));
            newIndices.add(newIndex);
        }

        newIndices.forEach(index -> chosenSelectionModelProperty.getValue().select(index));
        chosenSelectionModelProperty.getValue().select(newIndices.getFirst());
        refreshPreview();
    }

    public void resetDefaultLayout() {
        if (selectedLayoutProperty.getValue() instanceof TextBasedPreviewLayout layout) {
            layout.setText(TextBasedPreviewLayout.DEFAULT);
            refreshPreview();
        }
    }

    /// XML-Syntax-Highlighting for RichTextFX-Codearea created by (c) Carlos Martins (github:
    /// <a href="https://github.com/cmartins">@cemartins</a>)
    ///
    /// License: <a href="https://github.com/FXMisc/RichTextFX/blob/master/LICENSE">BSD-2-Clause</a>
    ///
    /// See also
    /// <a href="https://github.com/FXMisc/RichTextFX/blob/master/richtextfx-demos/README.md#xml-editor">https://github.com/FXMisc/RichTextFX/blob/master/richtextfx-demos/README.md#xml-editor</a>
    ///
    /// @param text to parse and highlight
    /// @return highlighted span for codeArea
    public StyleSpans<Collection<String>> computeHighlighting(String text) {
        final int GROUP_OPEN_BRACKET = 2;
        final int GROUP_ELEMENT_NAME = 3;
        final int GROUP_ATTRIBUTES_SECTION = 4;
        final int GROUP_CLOSE_BRACKET = 5;
        final int GROUP_ATTRIBUTE_NAME = 1;
        final int GROUP_EQUAL_SYMBOL = 2;
        final int GROUP_ATTRIBUTE_VALUE = 3;

        Matcher matcher = XML_TAG_PATTERN.matcher(text);
        int lastKeywordEnd = 0;
        StyleSpansBuilder<Collection<String>> spansBuilder = new StyleSpansBuilder<>();
        while (matcher.find()) {
            spansBuilder.add(List.of(), matcher.start() - lastKeywordEnd);
            if (matcher.group("COMMENT") != null) {
                spansBuilder.add(Set.of("comment"), matcher.end() - matcher.start());
            } else {
                if (matcher.group("ELEMENT") != null) {
                    String attributesText = matcher.group(GROUP_ATTRIBUTES_SECTION);

                    spansBuilder.add(Set.of("tagmark"), matcher.end(GROUP_OPEN_BRACKET) - matcher.start(GROUP_OPEN_BRACKET));
                    spansBuilder.add(Set.of("anytag"), matcher.end(GROUP_ELEMENT_NAME) - matcher.end(GROUP_OPEN_BRACKET));

                    if (!attributesText.isEmpty()) {
                        lastKeywordEnd = 0;

                        Matcher attributesMatcher = XML_ATTRIBUTES_PATTERN.matcher(attributesText);
                        while (attributesMatcher.find()) {
                            spansBuilder.add(List.of(), attributesMatcher.start() - lastKeywordEnd);
                            spansBuilder.add(Set.of("attribute"), attributesMatcher.end(GROUP_ATTRIBUTE_NAME) - attributesMatcher.start(GROUP_ATTRIBUTE_NAME));
                            spansBuilder.add(Set.of("tagmark"), attributesMatcher.end(GROUP_EQUAL_SYMBOL) - attributesMatcher.end(GROUP_ATTRIBUTE_NAME));
                            spansBuilder.add(Set.of("avalue"), attributesMatcher.end(GROUP_ATTRIBUTE_VALUE) - attributesMatcher.end(GROUP_EQUAL_SYMBOL));
                            lastKeywordEnd = attributesMatcher.end();
                        }
                        if (attributesText.length() > lastKeywordEnd) {
                            spansBuilder.add(List.of(), attributesText.length() - lastKeywordEnd);
                        }
                    }

                    lastKeywordEnd = matcher.end(GROUP_ATTRIBUTES_SECTION);

                    spansBuilder.add(Set.of("tagmark"), matcher.end(GROUP_CLOSE_BRACKET) - lastKeywordEnd);
                }
            }
            lastKeywordEnd = matcher.end();
        }
        spansBuilder.add(List.of(), text.length() - lastKeywordEnd);
        return spansBuilder.create();
    }

    public void dragOver(ListProperty<PreviewLayout> targetList, DragEvent event) {
        if (event.getDragboard().hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS) && acceptsDrop(targetList, localDragboard.getPreviewLayouts())) {
            event.acceptTransferModes(TransferMode.MOVE);
        }
    }

    /// 'Selected' accepts layouts from anywhere (adding or reordering). An available list only accepts layouts
    /// coming back from 'Selected' that belong to it: each layout type has exactly one available list.
    private boolean acceptsDrop(ListProperty<PreviewLayout> targetList, List<PreviewLayout> draggedLayouts) {
        if (targetList == chosenListProperty) {
            return true;
        }
        return (dragSourceList == chosenListProperty)
                && draggedLayouts.stream().allMatch(layout -> destinationFor(layout) == targetList);
    }

    public void dragDetected(ListProperty<PreviewLayout> sourceList, ObjectProperty<MultipleSelectionModel<PreviewLayout>> sourceSelectionModel, List<PreviewLayout> selectedLayouts, Dragboard dragboard) {
        ClipboardContent content = new ClipboardContent();
        content.put(DragAndDropDataFormats.PREVIEWLAYOUTS, "");
        dragboard.setContent(content);
        localDragboard.putPreviewLayouts(selectedLayouts);
        dragSourceList = sourceList;
        dragSourceSelectionModel = sourceSelectionModel;
    }

    /// This is called, when the user drops some PreviewLayouts either in the availableListView or in the empty space of chosenListView
    ///
    /// @param targetList one of the available lists or the chosen list
    public boolean dragDropped(ListProperty<PreviewLayout> targetList, Dragboard dragboard) {
        boolean success = false;

        if (dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)) {
            List<PreviewLayout> draggedLayouts = localDragboard.getPreviewLayouts();
            if (!draggedLayouts.isEmpty()) {
                // dropping into the empty space of the source list is no move
                if ((dragSourceList == targetList) || !acceptsDrop(targetList, draggedLayouts)) {
                    return false;
                }

                dragSourceSelectionModel.getValue().clearSelection();
                dragSourceList.getValue().removeAll(draggedLayouts);

                if (dragSourceList == chosenListProperty) {     // drag from 'Selected' list
                    returnToAvailable(draggedLayouts);
                } else {                                        // drag from an 'Available' list into 'Selected'
                    // prevents adding duplicate names
                    List<PreviewLayout> filteredLayouts = draggedLayouts.stream().filter(layout -> !chosenListProperty.contains(layout)).toList();
                    chosenListProperty.addAll(filteredLayouts);
                    if (!filteredLayouts.isEmpty()) {
                        lastRoutedLayoutProperty.setValue(filteredLayouts.getLast());
                    }
                }
                success = true;
            }
        }

        return success;
    }

    /// This is called, when the user drops some PreviewLayouts on another cell in chosenListView to sort them
    ///
    /// @param targetLayout the Layout, the user drops a layout on
    public boolean dragDroppedInChosenCell(PreviewLayout targetLayout, Dragboard dragboard) {
        boolean success = false;

        if (dragboard.hasContent(DragAndDropDataFormats.PREVIEWLAYOUTS)) {
            List<PreviewLayout> draggedSelectedLayouts = new ArrayList<>(localDragboard.getPreviewLayouts());
            if (!draggedSelectedLayouts.isEmpty()) {
                chosenSelectionModelProperty.getValue().clearSelection();
                int targetId = chosenListProperty.getValue().indexOf(targetLayout);

                // An empty cell reference below the last occupied row can resolve to -1 here.
                // Treat it the same as "no specific target".
                // Otherwise, the dragged cell gets consumed, placed in an invalid index, and drops into nothing
                if (targetId < 0) {
                    targetLayout = null;
                }
                // see https://stackoverflow.com/questions/28603224/sort-tableview-with-drag-and-drop-rows
                int onSelectedDelta = 0;
                while (draggedSelectedLayouts.contains(targetLayout)) {
                    onSelectedDelta = 1;
                    targetId--;
                    if (targetId < 0) {
                        targetId = 0;
                        targetLayout = null;
                        break;
                    }
                    targetLayout = chosenListProperty.getValue().get(targetId);
                }
                dragSourceSelectionModel.getValue().clearSelection();
                dragSourceList.getValue().removeAll(draggedSelectedLayouts);

                if (targetLayout != null) {
                    targetId = chosenListProperty.getValue().indexOf(targetLayout) + onSelectedDelta;
                } else if (targetId != 0) {
                    targetId = chosenListProperty.getValue().size();
                }

                List<PreviewLayout> filteredLayouts = draggedSelectedLayouts.stream().filter(layout -> !chosenListProperty.getValue().contains(layout)).toList();
                chosenListProperty.getValue().addAll(targetId, filteredLayouts);

                draggedSelectedLayouts.forEach(layout -> chosenSelectionModelProperty.getValue().select(layout));

                success = true;
            }
        }

        return success;
    }

    public BooleanProperty showAsExtraTabProperty() {
        return showAsExtraTabProperty;
    }

    public IntegerProperty tooltipDurationProperty() {
        return tooltipDuration;
    }

    public BooleanProperty showPreviewInEntryTableTooltip() {
        return showPreviewInEntryTableTooltip;
    }

    public ListProperty<PreviewLayout> cslListProperty() {
        return cslListProperty;
    }

    public ListProperty<PreviewLayout> customizedListProperty() {
        return customizedListProperty;
    }

    public ListProperty<PreviewLayout> bstListProperty() {
        return bstListProperty;
    }

    /// The available list a layout belongs to: each layout type has its own tab.
    public ListProperty<PreviewLayout> destinationFor(PreviewLayout layout) {
        return switch (layout) {
            case CitationStylePreviewLayout _ ->
                    cslListProperty;
            case TextBasedPreviewLayout _ ->
                    customizedListProperty;
            case BstPreviewLayout _ ->
                    bstListProperty;
        };
    }

    private void sortAvailableLists() {
        Stream.of(cslListProperty, customizedListProperty, bstListProperty).forEach(list -> list.sort(BY_DISPLAY_NAME));
    }

    public FilteredList<PreviewLayout> getFilteredCslLayouts() {
        return this.filteredCslLayouts;
    }

    public FilteredList<PreviewLayout> getFilteredCustomizedLayouts() {
        return this.filteredCustomizedLayouts;
    }

    public FilteredList<PreviewLayout> getFilteredBstLayouts() {
        return this.filteredBstLayouts;
    }

    public void setAvailableFilter(String searchTerm) {
        // need to filter on both csl and customized tabs now
        Predicate<PreviewLayout> predicate =
                preview -> searchTerm.isEmpty()
                        || preview.containsCaseIndependent(searchTerm);
        this.filteredCslLayouts.setPredicate(predicate);
        this.filteredCustomizedLayouts.setPredicate(predicate);
        this.filteredBstLayouts.setPredicate(predicate);
    }

    public ObjectProperty<MultipleSelectionModel<PreviewLayout>> availableSelectionModelProperty() {
        return availableSelectionModelProperty;
    }

    public ListProperty<PreviewLayout> chosenListProperty() {
        return chosenListProperty;
    }

    public ObjectProperty<MultipleSelectionModel<PreviewLayout>> chosenSelectionModelProperty() {
        return chosenSelectionModelProperty;
    }

    public BooleanProperty selectedIsEditableProperty() {
        return selectedIsEditableProperty;
    }

    public ObjectProperty<PreviewLayout> selectedLayoutProperty() {
        return selectedLayoutProperty;
    }

    public StringProperty sourceTextProperty() {
        return sourceTextProperty;
    }

    public BooleanProperty shouldDownloadCoversProperty() {
        return shouldDownloadCovers;
    }

    public ObjectProperty<PreviewLayout> lastRoutedLayoutProperty() {
        return lastRoutedLayoutProperty;
    }

    public StringProperty newCustomizedStyleNameProperty() {
        return newCustomizedStyleNameProperty;
    }

    /// Adds a BST file to the 'BST' list and selects it.
    public void addBstStyle(Path bstFile) {
        bstStylesPaths.add(bstFile);
        addToAvailableAndSelect(new BstPreviewLayout(bstFile));
    }

    /// Removes a user-added style. CSL styles are bundled and cannot be removed.
    public void removeStyle(PreviewLayout layout) {
        switch (layout) {
            case BstPreviewLayout bstLayout ->
                // Remove the path so it doesn't come back on restart
                    bstStylesPaths.remove(bstLayout.getFilePath());
            case TextBasedPreviewLayout _ -> {
            }
            case CitationStylePreviewLayout _ -> {
                return;
            }
        }
        destinationFor(layout).remove(layout);
        chosenListProperty.remove(layout);
        if (availableSelectionModelProperty.getValue().getSelectedItem() == layout) {
            availableSelectionModelProperty.getValue().clearSelection();
        }
    }

    /// Adds a customized style named after the name field. A blank name gets the next free default name.
    public void addCustomizedStyle() {
        resolveName(newCustomizedStyleNameProperty.getValue(), null).ifPresent(name -> {
            addToAvailableAndSelect(TextBasedPreviewLayout.fromStyle(
                    new CustomizedPreviewStyle(name, TextBasedPreviewLayout.DEFAULT),
                    layoutFormatterPreferences,
                    abbreviationRepository));
            newCustomizedStyleNameProperty.setValue("");
        });
    }

    private void addToAvailableAndSelect(PreviewLayout layout) {
        ListProperty<PreviewLayout> destination = destinationFor(layout);
        destination.add(layout);
        destination.sort(BY_DISPLAY_NAME);
        availableSelectionModelProperty.getValue().clearSelection();
        availableSelectionModelProperty.getValue().select(layout);
        setPreviewLayout(layout);
    }

    /// Renames the given TextBasedPreviewLayout to `newName`. Other layout types are ignored.
    /// Names follow the same rules as for new styles, see [#resolveName]. The customized list is resorted after a successful rename.
    /// [impl->feat~entry-preview.rename-custom-style~1]
    public void renameStyle(@NonNull String newName, PreviewLayout previewLayout) {
        if (!(previewLayout instanceof TextBasedPreviewLayout textLayout)
                || newName.trim().equals(textLayout.getDisplayName())) {
            return;
        }
        resolveName(newName, textLayout).ifPresent(name -> {
            textLayout.setName(name);
            customizedListProperty.sort(BY_DISPLAY_NAME);
        });
    }

    /// Trims the requested name; a blank one becomes the next free default name. Warns the user and returns
    /// empty if the name is already taken.
    ///
    /// @param layout the layout being renamed, so it does not clash with its own name
    private Optional<String> resolveName(String requestedName, @Nullable PreviewLayout layout) {
        String trimmed = requestedName.trim();
        if (trimmed.isEmpty()) {
            return Optional.of(nextDefaultName(layout));
        }
        if (isNameTaken(trimmed, layout)) {
            dialogService.showWarningDialogAndWait(
                    Localization.lang("Error"),
                    Localization.lang("A style with this name already exists."));
            return Optional.empty();
        }
        return Optional.of(trimmed);
    }

    /// A name is unique across all layouts, ignoring case.
    ///
    /// @param except the layout being renamed, so it does not clash with its own name
    private boolean isNameTaken(String name, @Nullable PreviewLayout except) {
        return Stream.of(cslListProperty, customizedListProperty, bstListProperty, chosenListProperty)
                     .flatMap(List::stream)
                     .filter(existing -> existing != except)
                     .anyMatch(existing -> existing.getDisplayName().equalsIgnoreCase(name));
    }

    /// @param except the layout being renamed, so it can keep a default name it already has
    private String nextDefaultName(@Nullable PreviewLayout except) {
        String candidate = Localization.lang("Customized preview style");
        for (int counter = 1; isNameTaken(candidate, except); counter++) {
            candidate = Localization.lang("Customized preview style %0", Integer.toString(counter));
        }
        return candidate;
    }

    private <T extends PreviewLayout, R> Set<R> chosenOfType(Class<T> type, Function<T, R> key) {
        return chosenListProperty.stream()
                                 .filter(type::isInstance)
                                 .map(type::cast)
                                 .map(key)
                                 .collect(Collectors.toSet());
    }
}
