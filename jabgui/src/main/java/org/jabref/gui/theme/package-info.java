/// Theming of the JavaFX user interface: which stylesheets every scene gets, and keeping them
/// current when preferences, the operating system's color scheme, or a watched CSS file change.
///
/// [ThemeManager] installs the stylesheets on each scene. [ThemePreset] lists the selectable
/// themes: JabRef's own and the community ones, all bundled from
/// <https://themes.jabref.org/>, each with a bundled screenshot. [ThemeGalleryView] shows these as
/// cards to pick from in the preferences, [ThemePreviewView] as the preview in the welcome tab's
/// quick settings. [ThemeColorScheme] is the light/dark/follow-system choice, and [StyleSheet] wraps a CSS
/// source (classpath resource, file, or data URL).
///
/// The appearance settings that drive this package live in [org.jabref.gui.preferences.appearance].
/// How users write their own theme is described at <https://docs.jabref.org/advanced/custom-themes>.
package org.jabref.gui.theme;
