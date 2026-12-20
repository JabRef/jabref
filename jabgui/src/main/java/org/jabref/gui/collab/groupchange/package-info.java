/// Handling an external change to the groups tree: applying it and reviewing it before acceptance.
///
/// - [GroupChange] applies the externally modified groups tree when the change is accepted.
/// - [GroupChangeDetailsView] shows the groups tree in JabRef and on disk side by side, with differences highlighted.
/// - [GroupMembershipDiffView] shows, per group, how many entries were added or removed and which entries changed.

package org.jabref.gui.collab.groupchange;
