package org.jabref.gui.slr;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import javafx.beans.binding.Bindings;
import javafx.beans.property.Property;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.stage.Window;

import org.jabref.gui.DialogService;
import org.jabref.gui.WorkspacePreferences;
import org.jabref.gui.util.DirectoryDialogConfiguration;
import org.jabref.logic.crawler.StudyRepository;
import org.jabref.logic.crawler.StudyYamlParser;
import org.jabref.logic.exporter.SearchRxivExporter;
import org.jabref.logic.git.GitHandler;
import org.jabref.logic.git.preferences.GitPreferences;
import org.jabref.logic.importer.ImportFormatPreferences;
import org.jabref.logic.importer.ImporterPreferences;
import org.jabref.logic.importer.SearchBasedFetcher;
import org.jabref.logic.importer.WebFetchers;
import org.jabref.logic.importer.fetcher.ACMPortalFetcher;
import org.jabref.logic.importer.fetcher.CompositeSearchBasedFetcher;
import org.jabref.logic.importer.fetcher.DBLPFetcher;
import org.jabref.logic.importer.fetcher.IEEE;
import org.jabref.logic.importer.fetcher.SpringerNatureWebFetcher;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.StringUtil;
import org.jabref.model.study.Study;
import org.jabref.model.study.StudyCatalog;
import org.jabref.model.study.StudyQuery;

import org.eclipse.jgit.api.errors.GitAPIException;
import org.jspecify.annotations.NonNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/// This class provides a model for managing study definitions.
/// To visualize the model one can bind the properties to UI elements.
public class ManageStudyDefinitionViewModel {
    private static final Logger LOGGER = LoggerFactory.getLogger(ManageStudyDefinitionViewModel.class);

    private static final Set<String> DEFAULT_SELECTION = Set.of(
            ACMPortalFetcher.FETCHER_NAME,
            IEEE.FETCHER_NAME,
            SpringerNatureWebFetcher.FETCHER_NAME,
            DBLPFetcher.FETCHER_NAME);

    private final StringProperty title = new SimpleStringProperty();
    private final ObservableList<String> authors = FXCollections.observableArrayList();
    private final ObservableList<String> researchQuestions = FXCollections.observableArrayList();
    private final ObservableList<StudyQuery> queries = FXCollections.observableArrayList();
    /// Catalogs with different overrides per query at load, mapped to the shown value
    private final Map<String, String> mixedNativeQueries = new HashMap<>();
    /// Limits of the loaded study. They are not shown in the dialog, but have to be kept when saving.
    private final Map<String, Integer> maxResultsByCatalog = new HashMap<>();
    private final int maxResultsPerCatalog;

    // Observe changes to each item's enabledProperty so bindings re-evaluate when catalogs are toggled
    private final ObservableList<StudyCatalogItem> catalogs = FXCollections.observableArrayList(
            item -> new javafx.beans.Observable[] {item.enabledProperty()}
    );

    // Hold the complement of databases for the selector
    private final SimpleStringProperty directory = new SimpleStringProperty();

    private final DialogService dialogService;

    private final WorkspacePreferences workspacePreferences;
    private final GitPreferences gitPreferences;

    private final StringProperty titleValidationMessage = new SimpleStringProperty();
    private final StringProperty authorsValidationMessage = new SimpleStringProperty();
    private final StringProperty questionsValidationMessage = new SimpleStringProperty();
    private final StringProperty queriesValidationMessage = new SimpleStringProperty();
    private final StringProperty catalogsValidationMessage = new SimpleStringProperty();
    private final StringProperty validationHeaderMessage = new SimpleStringProperty();

    /// Constructor for a new study
    public ManageStudyDefinitionViewModel(ImportFormatPreferences importFormatPreferences,
                                          ImporterPreferences importerPreferences,
                                          @NonNull WorkspacePreferences workspacePreferences,
                                          @NonNull GitPreferences gitPreferences,
                                          @NonNull DialogService dialogService) {
        catalogs.addAll(WebFetchers.getSearchBasedFetchers(importFormatPreferences, importerPreferences)
                                   .stream()
                                   .map(SearchBasedFetcher::getName)
                                   // The user wants to select specific fetchers
                                   // The fetcher summarizing ALL fetchers can be emulated by selecting ALL fetchers (which happens rarely when doing an SLR)
                                   .filter(name -> !CompositeSearchBasedFetcher.FETCHER_NAME.equals(name))
                                   .map(name -> {
                                       boolean enabled = DEFAULT_SELECTION.contains(name);
                                       return new StudyCatalogItem(name, enabled);
                                   })
                                   .toList());
        this.maxResultsPerCatalog = Study.DEFAULT_MAX_RESULTS_PER_CATALOG;
        this.dialogService = dialogService;
        this.workspacePreferences = workspacePreferences;
        this.gitPreferences = gitPreferences;

        initializeValidationBindings();
    }

    /// Constructor for an existing study
    ///
    /// @param study          The study to initialize the UI from
    /// @param studyDirectory The path where the study resides
    public ManageStudyDefinitionViewModel(@NonNull Study study,
                                          @NonNull Path studyDirectory,
                                          ImportFormatPreferences importFormatPreferences,
                                          ImporterPreferences importerPreferences,
                                          @NonNull WorkspacePreferences workspacePreferences,
                                          @NonNull GitPreferences gitPreferences,
                                          @NonNull DialogService dialogService) {
        this.gitPreferences = gitPreferences;
        // copy the content of the study object into the UI fields
        authors.addAll(study.getAuthors());
        title.setValue(study.getTitle());
        researchQuestions.addAll(study.getResearchQuestions());
        queries.addAll(study.getQueries());
        maxResultsPerCatalog = study.getMaxResultsPerCatalog();
        study.getCatalogs().forEach(catalog ->
                catalog.getMaxResults().ifPresent(maxResults -> maxResultsByCatalog.put(catalog.getName(), maxResults)));
        Map<String, StudyCatalog> catalogsByName = study.getCatalogs().stream()
                                                        .collect(Collectors.toMap(StudyCatalog::getName, catalog -> catalog));
        catalogs.addAll(WebFetchers.getSearchBasedFetchers(importFormatPreferences, importerPreferences)
                                   .stream()
                                   .map(SearchBasedFetcher::getName)
                                   // The user wants to select specific fetchers
                                   // The fetcher summarizing ALL fetchers can be emulated by selecting ALL fetchers (which happens rarely when doing an SLR)
                                   .filter(name -> !CompositeSearchBasedFetcher.FETCHER_NAME.equals(name))
                                   .map(name -> {
                                       StudyCatalog savedCatalog = catalogsByName.get(name);
                                       boolean enabled = savedCatalog != null && savedCatalog.isEnabled();
                                       String reason = savedCatalog != null ? savedCatalog.getReason() : "";
                                       String nativeQuery = loadNativeQuery(name);
                                       return new StudyCatalogItem(name, enabled, reason, nativeQuery);
                                   })
                                   .toList());

        this.directory.set(studyDirectory.toString());
        this.workspacePreferences = workspacePreferences;
        this.dialogService = dialogService;

        initializeValidationBindings();
    }

    /// Returns the native query to show for the catalog and records it if the queries differ.
    private String loadNativeQuery(String catalogName) {
        List<String> nativeQueries = queries.stream()
                                            .map(query -> query.getCatalogOverride(catalogName).orElse(""))
                                            .distinct()
                                            .toList();
        String nativeQuery = nativeQueries.stream()
                                          .filter(StringUtil::isNotBlank)
                                          .findFirst()
                                          .orElse("");
        if (nativeQueries.size() > 1) {
            mixedNativeQueries.put(catalogName, nativeQuery);
        }
        return nativeQuery;
    }

    private void initializeValidationBindings() {
        titleValidationMessage.bind(Bindings.when(title.isEmpty())
                                            .then(Localization.lang("Study title is required"))
                                            .otherwise(""));

        authorsValidationMessage.bind(Bindings.when(Bindings.isEmpty(authors))
                                              .then(Localization.lang("At least one author is required"))
                                              .otherwise(""));

        questionsValidationMessage.bind(Bindings.when(Bindings.isEmpty(researchQuestions))
                                                .then(Localization.lang("At least one research question is required"))
                                                .otherwise(""));

        queriesValidationMessage.bind(Bindings.when(Bindings.isEmpty(queries))
                                              .then(Localization.lang("At least one query is required"))
                                              .otherwise(""));

        catalogsValidationMessage.bind(Bindings.when(
                                                       Bindings.createBooleanBinding(() ->
                                                               catalogs.stream().noneMatch(StudyCatalogItem::isEnabled), catalogs))
                                               .then(Localization.lang("At least one catalog must be selected"))
                                               .otherwise(""));

        validationHeaderMessage.bind(Bindings.when(
                                                     Bindings.or(
                                                             Bindings.or(
                                                                     Bindings.or(
                                                                             Bindings.or(title.isEmpty(), Bindings.isEmpty(authors)),
                                                                             Bindings.isEmpty(researchQuestions)
                                                                     ),
                                                                     Bindings.isEmpty(queries)
                                                             ),
                                                             Bindings.createBooleanBinding(() ->
                                                                     catalogs.stream().noneMatch(StudyCatalogItem::isEnabled), catalogs)
                                                     ))
                                             .then(Localization.lang("In order to proceed:"))
                                             .otherwise(""));
    }

    public StringProperty getTitle() {
        return title;
    }

    public StringProperty getDirectory() {
        return directory;
    }

    public ObservableList<String> getAuthors() {
        return authors;
    }

    public ObservableList<String> getResearchQuestions() {
        return researchQuestions;
    }

    public ObservableList<StudyQuery> getQueries() {
        return queries;
    }

    public ObservableList<StudyCatalogItem> getCatalogs() {
        return catalogs;
    }

    public void addAuthor(String author) {
        if (author.isBlank()) {
            return;
        }
        authors.add(author);
    }

    public void addResearchQuestion(String researchQuestion) {
        if (researchQuestion.isBlank() || researchQuestions.contains(researchQuestion)) {
            return;
        }
        researchQuestions.add(researchQuestion);
    }

    public void addQuery(String query) {
        if (query.isBlank()) {
            return;
        }
        queries.add(new StudyQuery(query));
    }

    public SlrStudyAndDirectory saveStudy() {
        Study study = buildStudy();
        Path studyDirectory;
        final String studyDirectoryAsString = directory.getValueSafe();
        try {
            studyDirectory = Path.of(studyDirectoryAsString);
        } catch (InvalidPathException _) {
            LOGGER.error("Invalid path was provided: {}", studyDirectoryAsString);
            dialogService.notify(Localization.lang("Unable to write to %0.", studyDirectoryAsString));
            // We do not assume another path - we return that there is an invalid object.
            return null;
        }
        Path studyDefinitionFile = studyDirectory.resolve(StudyRepository.STUDY_DEFINITION_FILE_NAME);
        try {
            new StudyYamlParser().writeStudyYamlFile(study, studyDefinitionFile);
        } catch (IOException e) {
            LOGGER.error("Could not write study file {}", studyDefinitionFile, e);
            dialogService.notify(Localization.lang("Please enter a valid file path.") +
                    ": " + studyDirectoryAsString);
            // We do not assume another path - we return that there is an invalid object.
            return null;
        }

        try {
            new GitHandler(studyDirectory, gitPreferences).createCommitOnCurrentBranch("Update study definition", false);
        } catch (IOException | GitAPIException e) {
            LOGGER.error("Could not commit study definition file in directory {}", studyDirectory, e);
            dialogService.notify(Localization.lang("Please enter a valid file path.") +
                    ": " + studyDirectory);
            // We continue nevertheless as the directory itself could be valid
        }

        return new SlrStudyAndDirectory(study, studyDirectory);
    }

    /// Builds a [Study] from the current UI state without persisting it.
    public Study buildStudy() {
        Study study = new Study(
                authors,
                title.getValueSafe(),
                researchQuestions,
                buildQueries(),
                catalogs.stream()
                        .filter(StudyCatalogItem::isEnabled)
                        .map(this::buildCatalog)
                        .toList());
        study.setMaxResultsPerCatalog(maxResultsPerCatalog);
        return study;
    }

    private StudyCatalog buildCatalog(StudyCatalogItem item) {
        StudyCatalog catalog = new StudyCatalog(item.getName(), item.isEnabled(), item.getReason());
        Optional.ofNullable(maxResultsByCatalog.get(item.getName()))
                .ifPresent(catalog::setMaxResults);
        return catalog;
    }

    /// Returns copies of the queries with the edited native queries applied
    private List<StudyQuery> buildQueries() {
        // Keep differing per-query overrides unless the user edited the cell
        List<StudyCatalogItem> catalogsToApply = catalogs.stream()
                                                         .filter(StudyCatalogItem::isEnabled)
                                                         .filter(catalog -> !catalog.getNativeQuery().equals(mixedNativeQueries.get(catalog.getName())))
                                                         .toList();
        return queries.stream().map(query -> {
            Map<String, String> catalogSpecific = new LinkedHashMap<>(query.getCatalogSpecific());
            for (StudyCatalogItem catalog : catalogsToApply) {
                catalogSpecific.keySet().removeIf(key -> key.equalsIgnoreCase(catalog.getName()));
                if (StringUtil.isNotBlank(catalog.getNativeQuery())) {
                    catalogSpecific.put(catalog.getName(), catalog.getNativeQuery());
                }
            }
            StudyQuery copy = new StudyQuery(query.getQuery());
            copy.setCatalogSpecific(catalogSpecific);
            return copy;
        }).toList();
    }

    public Property<String> titleProperty() {
        return title;
    }

    public void setStudyDirectory(Optional<Path> studyRepositoryRoot) {
        getDirectory().setValue(studyRepositoryRoot.map(Path::toString).orElseGet(() -> getDirectory().getValueSafe()));
    }

    public void deleteAuthor(String item) {
        authors.remove(item);
    }

    public void deleteQuestion(String item) {
        researchQuestions.remove(item);
    }

    public void deleteQuery(StudyQuery item) {
        queries.remove(item);
    }

    public void initializeSelectedCatalogs() {
        List<String> selectedCatalogs = workspacePreferences.getSelectedSlrCatalogs();
        for (StudyCatalogItem catalog : catalogs) {
            catalog.setEnabled(selectedCatalogs.contains(catalog.getName()));
        }
    }

    public void updateSelectedCatalogs() {
        List<String> selectedCatalogsList = catalogs.stream()
                                                    .filter(StudyCatalogItem::isEnabled)
                                                    .map(StudyCatalogItem::getName)
                                                    .toList();

        workspacePreferences.setSelectedSlrCatalogs(selectedCatalogsList);
    }

    public StringProperty validationHeaderMessageProperty() {
        return validationHeaderMessage;
    }

    public StringProperty titleValidationMessageProperty() {
        return titleValidationMessage;
    }

    public StringProperty authorsValidationMessageProperty() {
        return authorsValidationMessage;
    }

    public StringProperty questionsValidationMessageProperty() {
        return questionsValidationMessage;
    }

    public StringProperty queriesValidationMessageProperty() {
        return queriesValidationMessage;
    }

    public StringProperty catalogsValidationMessageProperty() {
        return catalogsValidationMessage;
    }

    public void shareOnSearchRxiv(Path initialDirectory, Window owner) {
        Study study = buildStudy();
        if (study.getCatalogs().isEmpty()) {
            dialogService.notify(Localization.lang("Please select at least one catalog."));
            return;
        }

        DirectoryDialogConfiguration config = new DirectoryDialogConfiguration.Builder()
                .withInitialDirectory(initialDirectory)
                .build();

        dialogService.showDirectorySelectionDialog(config, owner).ifPresent(exportDirectory -> {
            try {
                new SearchRxivExporter().export(study, exportDirectory);
                dialogService.notify(Localization.lang("Exported search queries for SearchRxiv."));
            } catch (IOException e) {
                LOGGER.error("Could not export search queries for SearchRxiv", e);
                dialogService.notify(Localization.lang("Could not export search queries."));
            }
        });
    }
}
