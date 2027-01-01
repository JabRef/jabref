package org.jabref.gui.desktop.os;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;

import javafx.application.HostServices;
import javafx.collections.FXCollections;

import org.jabref.gui.DialogService;
import org.jabref.gui.Notifications;
import org.jabref.gui.clipboard.ClipBoardManager;
import org.jabref.gui.externalfiletype.CustomExternalFileType;
import org.jabref.gui.externalfiletype.ExternalFileType;
import org.jabref.gui.frame.ExternalApplicationsPreferences;
import org.jabref.gui.icon.IconTheme;
import org.jabref.gui.preferences.GuiPreferences;
import org.jabref.gui.testutils.JavaFxTest;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/// The "browser" in these tests is a shell script recording its argument, so the assertions catch
/// any URL mangling on the way to the external application (the regression fixed here: routing
/// online links through `Path.of`, which collapses `https://` and truncates query strings).
@NullMarked
@DisabledOnOs(OS.WINDOWS)
class NativeDesktopTest extends JavaFxTest {

    private static final String URL_WITH_QUERY = "https://journals.plos.org/plosmedicine/article/file?id=10.1371/journal.pmed.1004085&type=printable";

    @TempDir Path tempDir;

    private Path recorder;
    private Path recorded;

    @BeforeEach
    void setUp() throws IOException {
        recorded = tempDir.resolve("recorded.txt");
        recorder = tempDir.resolve("recorder.sh");
        Files.writeString(recorder, "#!/bin/sh\nprintf '%s' \"$1\" > " + recorded + "\n");
        Files.setPosixFilePermissions(recorder, EnumSet.allOf(PosixFilePermission.class));
    }

    private String recordedArgument() throws IOException, InterruptedException {
        for (int i = 0; i < 100; i++) {
            if (Files.exists(recorded) && !Files.readString(recorded).isEmpty()) {
                return Files.readString(recorded);
            }
            Thread.sleep(50);
        }
        return "";
    }

    @Test
    void openBrowserPassesFullUrlToCustomBrowser() throws IOException, InterruptedException {
        ExternalFileType htmlType = new CustomExternalFileType("URL", "html", "text/html", recorder.toString(), "www", IconTheme.JabRefIcons.WWW);

        new Windows(mock(HostServices.class), preferencesWith(htmlType), mock(ClipBoardManager.class)).openBrowser(URL_WITH_QUERY);

        assertEquals(URL_WITH_QUERY, recordedArgument());
    }

    @Test
    void windowsOpenFileWithApplicationKeepsUrlIntact() throws IOException, InterruptedException {
        // The Windows implementation is executable on POSIX, which is enough to pin down that the
        // URL is passed through verbatim instead of being run through Path.of
        new Windows(mock(HostServices.class), preferencesWith(), mock(ClipBoardManager.class)).openFileWithApplication(URL_WITH_QUERY, recorder.toString());

        assertEquals(URL_WITH_QUERY, recordedArgument());
    }

    @Test
    void openBrowserPassesFullUrlToShowDocument() throws IOException {
        HostServices hostServices = mock(HostServices.class);

        NativeDesktop.create(hostServices, preferencesWith(), mock(ClipBoardManager.class)).openBrowser(URL_WITH_QUERY);

        verify(hostServices, timeout(5000)).showDocument(URL_WITH_QUERY);
    }

    @Test
    void openBrowserUsesSystemHandlerForUnparseableUrl() throws IOException {
        NativeDesktop desktop = spy(NativeDesktop.create(mock(HostServices.class), preferencesWith(), mock(ClipBoardManager.class)));
        doNothing().when(desktop).openUrlWithSystemHandler(anyString());
        String urlWithSpace = "https://example.org/some path?x=1&y=2";

        desktop.openBrowser(urlWithSpace);

        verify(desktop).openUrlWithSystemHandler(urlWithSpace);
    }

    @Test
    void openBrowserUsesSystemHandlerForMailto() throws IOException {
        HostServices hostServices = mock(HostServices.class);
        NativeDesktop desktop = spy(NativeDesktop.create(hostServices, preferencesWith(), mock(ClipBoardManager.class)));
        doNothing().when(desktop).openUrlWithSystemHandler(anyString());

        desktop.openBrowser("mailto:someone@example.org");

        verify(desktop).openUrlWithSystemHandler("mailto:someone@example.org");
        verifyNoInteractions(hostServices);
    }

    @Test
    void openBrowserShowPopupNotifiesWhenTheLaunchCannotBeConfirmed() {
        DialogService dialogService = mock(DialogService.class);
        NativeDesktop desktop = NativeDesktop.create(mock(HostServices.class), preferencesWith(), mock(ClipBoardManager.class));

        // The notification closes itself through a JavaFX animation
        interact(() -> desktop.openBrowserShowPopup(URL_WITH_QUERY, dialogService));

        verify(dialogService).notify(isA(Notifications.UiNotification.class));
    }

    @Test
    void openBrowserShowPopupDoesNotNotifyForTheSystemHandler() throws IOException {
        DialogService dialogService = mock(DialogService.class);
        NativeDesktop desktop = spy(NativeDesktop.create(mock(HostServices.class), preferencesWith(), mock(ClipBoardManager.class)));
        doNothing().when(desktop).openUrlWithSystemHandler(anyString());

        desktop.openBrowserShowPopup("mailto:someone@example.org", dialogService);

        verify(dialogService, never()).notify(isA(Notifications.UiNotification.class));
    }

    @Test
    void revealFileUsesThePlatformSelectorWithACustomFileBrowserConfigured() throws IOException {
        GuiPreferences preferences = preferencesWith();
        ExternalApplicationsPreferences externalApplications = preferences.getExternalApplicationsPreferences();
        when(externalApplications.useCustomFileBrowser()).thenReturn(true);
        when(externalApplications.getCustomFileBrowserCommand()).thenReturn(List.of(recorder.toString(), "%DIR%"));
        NativeDesktop desktop = spy(NativeDesktop.create(mock(HostServices.class), preferences, mock(ClipBoardManager.class)));
        doNothing().when(desktop).openFolderAndSelectFileWithDefaultFileBrowser(any(Path.class));
        Path backup = Path.of("backups", "reviewed.bib");

        desktop.revealFileInSystemFileBrowser(backup);

        verify(desktop).openFolderAndSelectFileWithDefaultFileBrowser(backup.toAbsolutePath());
    }

    private static GuiPreferences preferencesWith(ExternalFileType... externalFileTypes) {
        ExternalApplicationsPreferences externalApplicationsPreferences = mock(ExternalApplicationsPreferences.class);
        when(externalApplicationsPreferences.getExternalFileTypes()).thenReturn(FXCollections.observableSet(externalFileTypes));
        GuiPreferences preferences = mock(GuiPreferences.class);
        when(preferences.getExternalApplicationsPreferences()).thenReturn(externalApplicationsPreferences);
        return preferences;
    }
}
