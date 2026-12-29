---
nav_order: 4
has_children: true
---
# Decision Records

Below, all "architectural decision records" for JabRef are listed.
This list uses the TOC functionality of the [Just the Docs Jekyll template](https://just-the-docs.github.io/just-the-docs/).

For new ADRs, please use [adr-template.md](adr-template.md) as basis.
More information on MADR is available at <https://adr.github.io/madr/>.
General information about architectural decision records is available at <https://adr.github.io/>.

Writer integration decisions:

- [ADR-0067: Use Pandoc to convert BST output](0067-use-pandoc-for-bst-conversion.md) — conversion rationale and current BST pipeline.
- [ADR-0068: Use a preference to handle Zotero reference marks](0068-use-a-preference-for-Zotero-compatibility-mode.md) — compatibility preference and historical encoding, partially superseded by ADR-0084.
- [ADR-0084: Use canonical Writer citation marks across style families](0084-canonical-writer-citations.md) — current identity, rendering, migration, and conversion policy.

Keyring decisions:

- [ADR-0085: Store custom API keys in one keyring item](0085-bundle-custom-api-keys.md).

File synchronization decisions:

- [ADR-0088: Merge sync conflicted copies without a known ancestor](0088-merge-sync-conflicted-copies-without-a-known-ancestor.md).

## All Decision Records

<!-- adrlog -->

- [ADR-0000](0000-use-markdown-architectural-decision-records.md) - Use Markdown Architectural Decision Records
- [ADR-0001](0001-use-crowdin-for-translations.md) - Use Crowdin for translations
- [ADR-0002](0002-use-slf4j-for-logging.md) - Use SLF4J together with log4j2 for logging
- [ADR-0003](0003-use-gradle-as-build-tool.md) - Use Gradle as build tool
- [ADR-0004](0004-use-mariadb-connector.md) - Use MariaDB Connector
- [ADR-0005](0005-fully-support-utf8-only-for-latex-files.md) - Fully Support UTF-8 Only For LaTeX Files
- [ADR-0006](0006-only-translated-strings-in-language-file.md) - Only translated strings in language file
- [ADR-0007](0007-human-readable-changelog.md) - Provide a human-readable changelog
- [ADR-0008](0008-use-public-final-instead-of-getters.md) - Use `public final` instead of getters to offer access to immutable variables
- [ADR-0009](0009-use-plain-junit5-for-testing.md) - Use Plain JUnit5 for advanced test assertions
- [ADR-0010](0010-use-h2-as-internal-database.md) - Use H2 as Internal SQL Database
- [ADR-0011](0011-test-external-links-in-documentation.md) - Test external links in documentation
- [ADR-0012](0012-handle-different-bibEntry-formats-of-fetchers.md) - Handle different bibentry formats of fetchers by adding a layer
- [ADR-0013](0013-add-native-support-biblatex-software.md) - Add Native Support for BibLatex-Software
- [ADR-0014](0014-separate-URL-creation-to-enable-proper-logging.md) - Separate URL creation to enable proper logging
- [ADR-0015](0015-support-an-abstract-query-syntax-for-query-conversion.md) - Query syntax design
- [ADR-0016](0016-mutable-preferences-objects.md) - Mutable preferences objects
- [ADR-0017](0017-allow-model-access-logic.md) - Allow org.jabref.model to access org.jabref.logic
- [ADR-0018](0018-use-regular-expression-to-split-multiple-sentence-titles.md) - Use regular expression to split multiple-sentence titles
- [ADR-0019](0019-implement-special-fields-as-separate-fields.md) - Implement special fields as separate fields
- [ADR-0020](0020-use-Jackson-to-parse-study-yml.md) - Use Jackson to parse study.yml
- [ADR-0021](0021-keep-study-as-a-dto.md) - Keep study as a DTO
- [ADR-0022](0022-remove-stop-words-during-query-transformation.md) - Remove stop words during query transformation
- [ADR-0023](0023-localized-preferences.md) - Localized Preferences
- [ADR-0024](0024-use-%23-as-indicator-for-BibTeX-string-constants.md) - Use `#` as indicator for BibTeX string constants
- [ADR-0025](0025-reviewdog-reviews.md) - Reviewdog findings are code reviews
- [ADR-0026](0026-use-jna-to-determine-default-directory.md) - Use Java Native Access to Determine Default Directory
- [ADR-0027](0027-synchronization.md) - Synchronization with remote databases
- [ADR-0028](0028-http-return-bibtex-string.md) - Return BibTeX string and CSL Item JSON in the API
- [ADR-0029](0029-cff-export-multiple-entries.md) - Exporting multiple entries to CFF
- [ADR-0030](0030-use-apache-commons-io-for-directory-monitoring.md) - Use Apache Commons IO for directory monitoring
- [ADR-0031](0031-use-current-tab-for-deciding-style-type-for-oo.md) - Use currently active tab in Select style (OO Panel) to decide style type
- [ADR-0032](0032-store-chats-in-local-user-folder.md) - Store Chats in a Local User Folder
- [ADR-0033](0033-store-chats-in-mvstore.md) - Store Chats in MVStore
- [ADR-0034](0034-use-citation-key-for-grouping-chat-messages.md) - Use Citation Key for Grouping Chat Messages
- [ADR-0035](0035-generate-embeddings-online.md) - Generate Embeddings Online
- [ADR-0036](0036-use-markdown-for-chat-content.md) - Use Markdown rendering for Chat Message Content
- [ADR-0037](0037-rag-architecture-implementation.md) - RAG Architecture Implementation
- [ADR-0038](0038-use-entryId-for-bibentries.md) - Use `BibEntry.getId` for BibEntries at Indexing
- [ADR-0039](0039-use-apache-velocity-as-template-engine.md) - Use Apache Velocity as template engine
- [ADR-0040](0040-display-front-cover-in-preview-tab.md) - Display front cover for book citations in the Preview tab
- [ADR-0041](0041-use-one-form-for-singular-and-plural.md) - Use one language string for pluralization localization
- [ADR-0042](0042-use-markdowntextflow-for-summarization-content.md) - Use `MarkdownTextFlow` for Summarization Content
- [ADR-0043](0043-show-merge-dialog-when-importing-a-single-pdf.md) - Show merge dialog when importing a single PDF
- [ADR-0044](0044-use-picocli-for-jabkit.md) - Use Picocli instead of Apache Commons CLI for JabKit
- [ADR-0045](0045-use-input-flag-always-for-input-files.md) - Use `--input` Flag Consistently for Reading Input Files
- [ADR-0046](0046-use-jbang-for-generating-index-files.md) - Use JBang for index file generation
- [ADR-0047](0047-use-references-heading-in-citations-tab.md) - Use References Headings in Citations Tab
- [ADR-0048](0048-jbang-script-modification-for-testing-in-ci.md) - JBang script modification for testing in CI
- [ADR-0049](0049-hardcode-fieldnames.md) - Hardcode `StandardField` names and use exact or customized names otherwise (disallow customization of `StandardField`s)
- [ADR-0050](0050-custom-code-style.md) - Use custom code style
- [ADR-0051](0051-handle-nested-json-paths.md) - How to handle nested JSON paths
- [ADR-0052](0052-jspecify-nullable-annotations.md) - Adopt JSpecify nullness annotations for compile-time null safety
- [ADR-0053](0053-nullness-checking-framework.md) - Null Checking Framework Selection
- [ADR-0054](0054-allow-using-jilt-in-tests.md) - Use Jilt staged builders for complex test configurations
- [ADR-0055](0055-dependency-injection-approach.md) - Usage of Dependency Injection
- [ADR-0056](0056-OCR-engine-selection.md) - ADR for OCR engine selection
- [ADR-0057](0057-allow-positional-input-file-argument.md) - Allow a Positional Input File Argument for `jabkit` Commands
- [ADR-0058](0058-use-djl-for-embeddings.md) - Use Deep Java Library for embeddings in AI features
- [ADR-0059](0059-use-cuid2-for-ai-library-id.md) - Use CUID2 for `aiLibraryId`
- [ADR-0060](0060-use-json-to-serialize-ai-messages.md) - Use JSON to serialize AI chat messages
- [ADR-0061](0061-jabsrv-reload-via-mtime-polling.md) - Reload edited libraries in jabsrv via mtime polling
- [ADR-0062](0062-separate-jabkit-commands-and-services.md) - Separate JabKit Commands and Services
- [ADR-0063](0063-use-picocli-exceptionhandler.md) - Use picocli ExceptionHandler for JabKit Error Handling
- [ADR-0064](0064-use-citation-js-mapping.md) - Use citation-js's mapping for CSL item type/field <-> BibLaTeX type/field conversion
- [ADR-0065](0065-download-url-input-files.md) - Accept an http(s)/ftp URL as `jabkit` Input File
- [ADR-0066](0066-index-automatic-group-tree-merges.md) - Index Automatic Group Tree Merges
- [ADR-0067](0067-use-pandoc-for-bst-conversion.md) - Use Pandoc to Convert BST Output for the LibreOffice Integration
- [ADR-0068](0068-use-a-preference-for-Zotero-compatibility-mode.md) - Use a Preference to Handle Zotero Reference Marks
- [ADR-0069](0069-preferences-search-registration-vs-scene-graph-scan.md) - Collect preferences search targets by builder registration, scanning only escape hatches
- [ADR-0070](0070-split-the-undo-manager-into-recording-and-gui-layers.md) - Undo as a value-based change journal, layered from jablib up to JavaFX
- [ADR-0071](0071-keyword-delimiter-normalization-as-cleanup.md) - Keyword delimiter normalization is a cleanup, applied on load and as a save action
- [ADR-0072](0072-shared-database-changes-stay-out-of-the-undo-journal.md) - Changes pulled from a shared database stay out of the undo journal
- [ADR-0073](0073-single-stable-branch-with-automatic-ports.md) - Use a single `stable` branch with label-driven, automated ports
- [ADR-0074](0074-shared-database-url-as-jabkit-input.md) - Accept a Shared Database URL as `jabkit` Input
- [ADR-0075](0075-use-stax-for-bounded-bibframe-rdfxml.md) - Use StAX with an in-memory tree for BIBFRAME RDF/XML import
- [ADR-0076](0076-support-bibframe-alongside-marc21.md) - Support BIBFRAME alongside MARC 21
- [ADR-0077](0077-use-conservative-text-evidence-for-pdf-authors.md) - Use conservative text evidence for PDF authors
- [ADR-0078](0078-store-custom-application-arguments.md) - Store custom application arguments separately
- [ADR-0079](0079-generate-git-commit-messages-in-english-only.md) - Generate Git commit messages in English only
- [ADR-0080](0080-use-compact-consistency-snapshots.md) - Use compact consistency snapshots
- [ADR-0081](0081-store-keyring-secrets-without-application-encryption.md) - Store keyring secrets without application-level encryption
- [ADR-0082](0082-open-long-windows-paths-with-the-url-protocol-handler.md) - Open long Windows paths with the URL protocol handler
- [ADR-0083](0083-share-bundled-ltwa-data.md) - Share bundled LTWA data
- [ADR-0084](0084-canonical-writer-citations.md) - Use canonical Writer citation marks across style families
- [ADR-0085](0085-bundle-custom-api-keys.md) - Store custom API keys in one keyring item
- [ADR-0086](0086-export-ordered-bibo-authors-and-creators.md) - Export ordered BIBO authors and Dublin Core creators
- [ADR-0087](0087-per-rule-modes-in-the-formatting-configuration.md) - Per-rule modes in the formatting configuration
- [ADR-0088](0088-merge-sync-conflicted-copies-without-a-known-ancestor.md) - Merge sync conflicted copies without a known ancestor

<!-- adrlogstop -->
