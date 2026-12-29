---
title: Merge sync conflicted copies without a known ancestor
nav_order: 88
parent: Decision Records
status: proposed
---
# Merge sync conflicted copies without a known ancestor
`adr~sync-conflicted-copy-merge~1`

Needs: impl

## Context and Problem Statement

Dropbox, Nextcloud, OneDrive, and Syncthing can leave a second copy of a library when two computers edit it before syncing.
The file at the original name is the merge destination. It may already include one computer's edits.
The copy's name and dates help with discovery and version checks. They do not identify the last version both computers shared.
[JabRef's Git integration](../code-howtos/git.md) can use a merge-base commit when it has the history of both sides.

## Considered Options

* Treat the file at the original name as the common ancestor. This minimizes prompts but can undo saved edits or restore deleted content.
* Require review of every difference. This preserves user control but also asks for decisions on ordinary additions.
* Automatically merge apparent additions and review changes to existing content or known deletions

## Decision Outcome

Chosen option: "Automatically merge apparent additions and review changes to existing content or known deletions", because it recovers likely additions without silently replacing or restoring content whose history is uncertain.

Record deletions seen when saving the library so JabRef can recognize them again after reopening.

For example, A deletes an entry and saves while B's conflicted copy still contains it. JabRef asks whether to keep the deletion or restore B's version. If both versions omit the entry, there is nothing to review. A deletion that predates the available record can still look like a new addition.

JabRef may offer to delete a reviewed copy once the result is saved. The user decides whether to delete it, and undoing the merge also undoes its record. Revisit this decision if JabRef can obtain a verifiable ancestor for both versions.

<!-- markdownlint-disable-file MD022 MD025 -->
