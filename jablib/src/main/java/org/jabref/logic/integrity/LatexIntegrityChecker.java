package org.jabref.logic.integrity;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.stream.Stream;

import javafx.util.Pair;

import org.jabref.logic.l10n.Localization;
import org.jabref.model.entry.BibEntry;
import org.jabref.model.entry.field.Field;
import org.jabref.model.entry.field.FieldFactory;
import org.jabref.model.entry.field.InternalField;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.ac.ed.ph.snuggletex.ErrorCode;
import uk.ac.ed.ph.snuggletex.InputError;
import uk.ac.ed.ph.snuggletex.SnuggleEngine;
import uk.ac.ed.ph.snuggletex.SnuggleInput;
import uk.ac.ed.ph.snuggletex.SnugglePackage;
import uk.ac.ed.ph.snuggletex.SnuggleSession;
import uk.ac.ed.ph.snuggletex.definitions.CoreErrorCode;
import uk.ac.ed.ph.snuggletex.definitions.CoreErrorGroup;

import static uk.ac.ed.ph.snuggletex.definitions.Globals.TEXT_MODE_ONLY;

/// Similar check to [HTMLCharacterChecker].
/// Here, we use <a href="https://github.com/davemckain/snuggletex">SnuggleTeX</a>, in the [HTMLCharacterChecker], it is searched for HTML characters.
///
/// Unescaped ampersands cannot be checked by SnuggleTeX, therefore the [LatexSpecialCharacterChecker] is available additionally.
public class LatexIntegrityChecker implements EntryChecker {

    private static final Logger LOGGER = LoggerFactory.getLogger(LatexIntegrityChecker.class);
    private static final SnuggleEngine ENGINE = new SnuggleEngine();
    private static final SnuggleSession SESSION;
    private static final ResourceBundle ERROR_MESSAGES = ENGINE.getPackages().getFirst().getErrorMessageBundle();
    private static final Set<ErrorCode> EXCLUDED_ERRORS = new HashSet<>();

    static {
        SnugglePackage snugglePackage = ENGINE.getPackages().getFirst();
        snugglePackage.addComplexCommand("textgreater", false, 0, TEXT_MODE_ONLY, null, null, null);
        snugglePackage.addComplexCommand("textless", false, 0, TEXT_MODE_ONLY, null, null, null);
        snugglePackage.addComplexCommand("textbackslash", false, 0, TEXT_MODE_ONLY, null, null, null);
        snugglePackage.addComplexCommand("textbar", false, 0, TEXT_MODE_ONLY, null, null, null);

        SESSION = ENGINE.createSession();
        SESSION.getConfiguration().setFailingFast(true);

        // '#' only allowed inside and command/environment definitions.
        EXCLUDED_ERRORS.add(CoreErrorCode.TTEG04);
    }

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        return entry.getFieldMap().entrySet().stream()
                    .filter(field -> FieldFactory.isLatexField(field.getKey()))
                    .flatMap(LatexIntegrityChecker::getUnescapedAmpersandsWithCount)
                    // Exclude all DOM building errors as this functionality is not used.
                    .filter(pair -> !pair.getValue().getErrorCode().getErrorGroup().equals(CoreErrorGroup.TDE))
                    // Exclude TTEM03 error for citation key field
                    .filter(pair -> !(pair.getValue().getErrorCode().equals(CoreErrorCode.TTEM03) && pair.getKey().equals(InternalField.KEY_FIELD)))
                    .filter(pair -> !EXCLUDED_ERRORS.contains(pair.getValue().getErrorCode()))
                    .filter(pair -> !isHandledBySpecialCharacterChecker(pair.getKey(), pair.getValue()))
                    .map(pair ->
                            new IntegrityMessage(errorMessageFormatHelper(pair.getValue().getErrorCode(), pair.getValue().getArguments()), entry, pair.getKey()))
                    .toList();
    }

    private static boolean isHandledBySpecialCharacterChecker(Field field, InputError error) {
        if (!LatexSpecialCharacterChecker.isCheckedField(field)) {
            return false;
        }

        return switch (error.getErrorCode()) {
            case CoreErrorCode.TTEM01,
                 CoreErrorCode.TTEM04 ->
                    true;
            case CoreErrorCode.TTEM03 ->
                    "_".contentEquals(error.getSlice().extract());
            case CoreErrorCode.TTEG00 -> {
                String terminator = error.getArguments()[0].toString();
                yield "$".equals(terminator) || "$$".equals(terminator);
            }
            default ->
                    false;
        };
    }

    private static Stream<Pair<Field, InputError>> getUnescapedAmpersandsWithCount(Map.Entry<Field, String> entry) {
        SESSION.reset();
        SnuggleInput input = new SnuggleInput(entry.getValue());
        try {
            SESSION.parseInput(input);
        } catch (IOException e) {
            LOGGER.error("Error at parsing", e);
            return Stream.empty();
        }
        if (SESSION.getErrors().isEmpty()) {
            return Stream.empty();
        }
        // Retrieve the first error only because it is likely to be more meaningful.
        // Displaying all (subsequent) faults may lead to confusion.
        // We further get a slight performance benefit from failing fast (see static config in class header).
        InputError error = SESSION.getErrors().getFirst();
        return Stream.of(new Pair<>(entry.getKey(), error));
    }

    public static String errorMessageFormatHelper(ErrorCode snuggleTexErrorCode, Object... arguments) {
        String snuggletexMessagePattern = LatexIntegrityChecker.ERROR_MESSAGES.getString(snuggleTexErrorCode.getName());
        String snuggletexErrorMessage = MessageFormat.format(snuggletexMessagePattern, arguments);
        return Localization.lang("LaTeX Warning: %0", snuggletexErrorMessage);
    }
}
