package org.jabref.gui.preferences;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import javafx.beans.property.ListProperty;
import javafx.beans.property.SimpleListProperty;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.scene.Node;

import org.jabref.gui.preferences.forms.PreferencesFormBuilder;

/// Filters the preference tabs by a search query and highlights the matching elements.
///
/// Tabs declare what is searchable themselves: the visible texts (with the node they caption)
/// come from [PreferencesTab#getSearchableElements()], extra invisible synonyms from
/// [PreferencesTab#getSearchKeywords()]. There is no scene-graph scanning.
class PreferencesSearchHandler {

    private static final PseudoClass SEARCH_HIGHLIGHT = PseudoClass.getPseudoClass("search-highlight");

    private final List<PreferencesTab> preferenceTabs;
    private final ListProperty<PreferencesTab> filteredPreferenceTabs;
    private final Map<PreferencesTab, List<SearchableElement>> searchableElements;

    /// The highlighted nodes per tab of the last search, in declaration order, so the dialog can scroll to the first one.
    private final Map<PreferencesTab, List<Node>> matchedNodes = new HashMap<>();

    PreferencesSearchHandler(List<PreferencesTab> preferenceTabs) {
        this.preferenceTabs = preferenceTabs;
        this.searchableElements = preferenceTabs.stream()
                                                .collect(Collectors.toMap(Function.identity(), PreferencesTab::getSearchableElements));
        this.filteredPreferenceTabs = new SimpleListProperty<>(FXCollections.observableArrayList(preferenceTabs));
    }

    public void filterTabs(String query) {
        clearHighlights();
        matchedNodes.clear();

        if (query.isBlank()) {
            filteredPreferenceTabs.setAll(preferenceTabs);
            return;
        }

        String searchQuery = query.toLowerCase(Locale.ROOT);
        filteredPreferenceTabs.setAll(preferenceTabs.stream()
                                                    .filter(tab -> tabMatchesQuery(tab, searchQuery))
                                                    .toList());
    }

    /// @return true if the query occurs in the tab's keywords or visible texts; matching visible
    ///         elements are highlighted as a side effect.
    private boolean tabMatchesQuery(PreferencesTab tab, String query) {
        boolean keywordMatches = tab.getSearchKeywords().stream()
                                    .anyMatch(keyword -> keyword.toLowerCase(Locale.ROOT).contains(query));

        List<SearchableElement> matches = searchableElements.get(tab).stream()
                                                            .filter(element -> element.text().toLowerCase(Locale.ROOT).contains(query))
                                                            .toList();
        matches.forEach(element -> element.highlighted().pseudoClassStateChanged(SEARCH_HIGHLIGHT, true));
        matchedNodes.put(tab, matches.stream().map(SearchableElement::node).toList());

        return keywordMatches || !matches.isEmpty();
    }

    private void clearHighlights() {
        searchableElements.values().stream()
                          .flatMap(List::stream)
                          .forEach(element -> element.highlighted().pseudoClassStateChanged(SEARCH_HIGHLIGHT, false));
    }

    /// A node in a region hidden by `visibleWhen` (e.g. the AI tab's connection test details) is not laid
    /// out and thus useless as a scroll target - the first match that is shown is what to scroll to.
    /// A match inside a closed expander (e.g. the theme gallery) counts as shown: the expander is
    /// opened for it. Checked when scrolling, not when searching: the region can be toggled in between.
    ///
    /// @return the first element the current query highlighted in the given tab that is shown, if any
    // [impl->req~ux.preferences.search-scroll~1]
    public Optional<Node> firstMatch(PreferencesTab tab) {
        return matchedNodes.getOrDefault(tab, List.of()).stream()
                           .filter(PreferencesFormBuilder::reveal)
                           .findFirst();
    }

    protected ListProperty<PreferencesTab> filteredPreferenceTabsProperty() {
        return filteredPreferenceTabs;
    }
}
