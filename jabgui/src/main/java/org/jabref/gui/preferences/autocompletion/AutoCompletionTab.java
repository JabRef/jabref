package org.jabref.gui.preferences.autocompletion;

import org.jabref.gui.DialogService;
import org.jabref.gui.desktop.os.NativeDesktop;
import org.jabref.gui.preferences.AbstractPreferenceTabView;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.preferences.forms.TagsFieldEditor;
import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.TaskExecutor;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;

import com.dlsc.gemsfx.TagsField;

public class AutoCompletionTab extends AbstractPreferenceTabView<AutoCompletionTabViewModel> {

    public AutoCompletionTab(GuiPreferences preferences,
                             DialogService dialogService,
                             TaskExecutor taskExecutor,
                             NativeDesktop nativeDesktop) {
        super(preferences, dialogService, taskExecutor, nativeDesktop);
        this.viewModel = new AutoCompletionTabViewModel(preferences.getAutoCompletePreferences());
        buildView();
    }

    @Override
    public String getTabName() {
        return Localization.lang("Autocompletion");
    }

    private void buildView() {
        TagsField<Field> autoCompleteFields = TagsFieldEditor.createForFields(FieldFactory.getAllFieldsWithOutInternal(), viewModel.autoCompleteFieldsProperty());

        setContent(form()
                .checkbox(Localization.lang("Use autocompletion"), viewModel.enableAutoCompleteProperty(),
                        useAutoCompletion -> useAutoCompletion.dependents(autoComplete -> autoComplete
                                .tagsField(Localization.lang("Affected fields"), autoCompleteFields)

                                .label(Localization.lang("Name format"))
                                .radioGroup(nameFormat -> nameFormat
                                        .radio(Localization.lang("Autocomplete names in 'Firstname Lastname' format only"), viewModel.autoCompleteFirstLastProperty())
                                        .radio(Localization.lang("Autocomplete names in 'Lastname, Firstname' format only"), viewModel.autoCompleteLastFirstProperty())
                                        .radio(Localization.lang("Autocomplete names in both formats"), viewModel.autoCompleteBothProperty()))

                                .label(Localization.lang("First names"))
                                .radioGroup(firstNames -> firstNames
                                        .radio(Localization.lang("Use abbreviated firstname whenever possible"), viewModel.firstNameModeAbbreviatedProperty())
                                        .radio(Localization.lang("Use full firstname whenever possible"), viewModel.firstNameModeFullProperty())
                                        .radio(Localization.lang("Use abbreviated and full firstname"), viewModel.firstNameModeBothProperty()))))

                .build());
    }
}
