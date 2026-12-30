package org.jabref.gui.preferences.groups;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;

public class GroupsTab extends AbstractPreferenceTabView<GroupsTabViewModel> {

    public GroupsTab(GuiPreferences preferences,
                     DialogService dialogService,
                     TaskExecutor taskExecutor,
                     NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new GroupsTabViewModel(preferences.getGroupsPreferences());
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Groups");
    }

    private void buildView() {
        setContent(form()

                .section(Localization.lang("View"), view -> view
                        .radioGroup(Localization.lang("When several groups are selected"), viewMode -> viewMode
                                .radio(Localization.lang("Display only entries belonging to all selected groups"), viewModel.groupViewModeIntersectionProperty())
                                .radio(Localization.lang("Display all entries belonging to one or more of the selected groups"), viewModel.groupViewModeUnionProperty()))
                        .checkbox(Localization.lang("Automatically assign new entry to selected groups"), viewModel.autoAssignGroupProperty())
                        .checkbox(Localization.lang("Automatically include selected entries when a new group is created"), viewModel.autoIncludeSelectedEntriesProperty())
                        .checkbox(Localization.lang("Display count of items in group"), viewModel.displayGroupCount())
                        .checkbox(Localization.lang("Show 'AI chat' in the context menu"), viewModel.showAiChatButtonProperty()))

                .build());
    }
}
