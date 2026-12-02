package org.jabref.logic.integrity;

import java.io.IOException;
import java.text.MessageFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;

import org.jabref.logic.l10n.Localization;
import org.jabref.logic.util.strings.LatexSpecialCharacters;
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
import uk.ac.ed.ph.snuggletex.definitions.LaTeXMode;
import uk.ac.ed.ph.snuggletex.dombuilding.MathEnvironmentHandler;
import uk.ac.ed.ph.snuggletex.dombuilding.MatrixHandler;
import uk.ac.ed.ph.snuggletex.dombuilding.VerbatimHandler;
import uk.ac.ed.ph.snuggletex.semantics.Interpretation;

import static uk.ac.ed.ph.snuggletex.definitions.Globals.ALL_MODES;
import static uk.ac.ed.ph.snuggletex.definitions.Globals.MATH_MODE_ONLY;
import static uk.ac.ed.ph.snuggletex.definitions.Globals.PARA_MODE_ONLY;
import static uk.ac.ed.ph.snuggletex.definitions.Globals.TEXT_MODE_ONLY;
import static uk.ac.ed.ph.snuggletex.definitions.LaTeXMode.LR;
import static uk.ac.ed.ph.snuggletex.definitions.LaTeXMode.MATH;
import static uk.ac.ed.ph.snuggletex.definitions.LaTeXMode.VERBATIM;

/// Similar check to [HTMLCharacterChecker].
/// Here, we use <a href="https://github.com/davemckain/snuggletex">SnuggleTeX</a>, in the [HTMLCharacterChecker], it is searched for HTML characters.
///
/// Unescaped ampersands cannot be checked by SnuggleTeX, therefore the [LatexSpecialCharacterChecker] is available additionally.
public class LatexIntegrityChecker implements EntryChecker {

    private static final Logger LOGGER = LoggerFactory.getLogger(LatexIntegrityChecker.class);
    private static final SnuggleEngine ENGINE = new SnuggleEngine();
    private static final ResourceBundle ERROR_MESSAGES = ENGINE.getPackages().getFirst().getErrorMessageBundle();
    private static final Set<ErrorCode> EXCLUDED_ERRORS = new HashSet<>();

    static {
        SnugglePackage snugglePackage = ENGINE.getPackages().getFirst();
        snugglePackage.addComplexCommand("textgreater", false, 0, TEXT_MODE_ONLY, null, null, null);
        snugglePackage.addComplexCommand("textless", false, 0, TEXT_MODE_ONLY, null, null, null);
        snugglePackage.addComplexCommand("textbackslash", false, 0, TEXT_MODE_ONLY, null, null, null);
        snugglePackage.addComplexCommand("textbar", false, 0, TEXT_MODE_ONLY, null, null, null);

        snugglePackage.addComplexCommand("cite", true, 1, ALL_MODES, new LaTeXMode[] {LR, VERBATIM}, null, null);
        snugglePackage.addComplexCommand("cite*", true, 1, ALL_MODES, new LaTeXMode[] {LR, VERBATIM}, null, null);
        snugglePackage.addComplexCommandOneArg("ref", false, ALL_MODES, VERBATIM, null, null);
        snugglePackage.addComplexCommandOneArg("ref*", false, ALL_MODES, VERBATIM, null, null);
        snugglePackage.addComplexCommandOneArg("label", false, ALL_MODES, VERBATIM, null, null);
        snugglePackage.addEnvironment("equation", TEXT_MODE_ONLY, MATH, (Interpretation) null, new MathEnvironmentHandler(), null);
        snugglePackage.addEnvironment("equation*", TEXT_MODE_ONLY, MATH, (Interpretation) null, new MathEnvironmentHandler(), null);
        snugglePackage.addEnvironment("smallmatrix", MATH_MODE_ONLY, MATH, Interpretation.TABULAR, new MatrixHandler(), null);
        snugglePackage.addEnvironment("verbatim*", PARA_MODE_ONLY, VERBATIM, (Interpretation) null, new VerbatimHandler(true), null);

        // '#' only allowed inside and command/environment definitions.
        EXCLUDED_ERRORS.add(CoreErrorCode.TTEG04);
    }

    @Override
    public List<IntegrityMessage> check(BibEntry entry) {
        SnuggleSession session = ENGINE.createSession();
        return entry.getFieldMap().entrySet().stream()
                    .filter(field -> FieldFactory.isLatexField(field.getKey()))
                    .flatMap(field -> findFirstReportableError(session, field.getKey(), field.getValue())
                            .map(error -> new IntegrityMessage(errorMessageFormatHelper(error.getErrorCode(), error.getArguments()), entry, field.getKey()))
                            .stream())
                    .toList();
    }

    private static boolean isReportable(Field field, InputError error) {
        ErrorCode code = error.getErrorCode();
        return !CoreErrorGroup.TDE.equals(code.getErrorGroup())
                && !(CoreErrorCode.TTEM03.equals(code) && InternalField.KEY_FIELD.equals(field))
                && !EXCLUDED_ERRORS.contains(code)
                && !isHandledBySpecialCharacterChecker(field, error);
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

    private static Optional<InputError> findFirstReportableError(SnuggleSession session, Field field, String value) {
        session.reset();
        session.getConfiguration().setFailingFast(true);
        List<InputError> errors = parse(session, value);
        if (errors.isEmpty()) {
            return Optional.empty();
        }
        InputError first = errors.getFirst();
        if (isReportable(field, first)) {
            return Optional.of(first);
        }

        // The first error can mask syntax errors that neither checker has reported yet.
        session.reset();
        session.getConfiguration().setFailingFast(false);
        String normalized = LatexSpecialCharacters.separateAdjacentInlineMath(value);
        return parse(session, normalized).stream()
                                         .filter(error -> isReportable(field, error))
                                         .findFirst();
    }

    private static List<InputError> parse(SnuggleSession session, String value) {
        try {
            session.parseInput(new SnuggleInput(value));
        } catch (IOException e) {
            LOGGER.error("Error at parsing", e);
            return List.of();
        }
        return session.getErrors();
    }

    public static String errorMessageFormatHelper(ErrorCode snuggleTexErrorCode, Object... arguments) {
        String snuggletexMessagePattern = LatexIntegrityChecker.ERROR_MESSAGES.getString(snuggleTexErrorCode.getName());
        String snuggletexErrorMessage = MessageFormat.format(snuggletexMessagePattern, arguments);
        return Localization.lang("LaTeX Warning: %0", snuggletexErrorMessage);
    }
}
