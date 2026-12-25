/// Core library of JabRef: the data model (`org.jabref.model`), the business logic
/// (`org.jabref.logic`) including importers, exporters, fetchers and search, and the
/// preferences. Has no JavaFX UI; all other modules build on it.
///
/// Entry points: [org.jabref.model.database.BibDatabaseContext] (an open library),
/// [org.jabref.model.entry.BibEntry], [org.jabref.logic.importer.ImportFormatReader],
/// [org.jabref.logic.exporter.ExporterFactory], and
/// [org.jabref.logic.openoffice.engine.CitationEngine] (Writer citation actions).
/// Start library validation with [org.jabref.logic.integrity.IntegrityCheck].
/// Bibliography text scanning, including inline URL diagnostics for BibLaTeX, is provided by
/// [org.jabref.logic.util.strings.LatexSpecialCharacters].
/// Writer style contracts live in [org.jabref.logic.openoffice.style]; family-specific helpers
/// live in [org.jabref.logic.openoffice.bst], [org.jabref.logic.openoffice.csl], and [org.jabref.logic.openoffice.jstyle].
///
/// @see <a href="https://devdocs.jabref.org/architecture-and-components.html">Architecture and components</a>
open module org.jabref.jablib {
    exports org.jabref.model;
    exports org.jabref.model.undo;
    exports org.jabref.logic;

    exports org.jabref.search;
    exports org.jabref.logic.search;
    exports org.jabref.logic.search.inmemory;
    exports org.jabref.logic.search.query;
    exports org.jabref.logic.search.sqlbased;
    exports org.jabref.logic.search.sqlbased.indexing;
    exports org.jabref.logic.search.sqlbased.retrieval;
    exports org.jabref.model.entry.field;
    exports org.jabref.model.search;
    exports org.jabref.model.search.query;
    exports org.jabref.model.util;
    exports org.jabref.logic.preferences;
    exports org.jabref.logic.importer;
    exports org.jabref.logic.bibtex;
    exports org.jabref.logic.browserext;
    exports org.jabref.logic.citationkeypattern;
    exports org.jabref.logic.exporter;
    exports org.jabref.logic.importer.fileformat;
    exports org.jabref.logic.jabrefonline;
    exports org.jabref.logic.journals;
    exports org.jabref.logic.l10n;
    exports org.jabref.logic.net;
    exports org.jabref.logic.os;
    exports org.jabref.logic.quality.consistency;
    exports org.jabref.logic.shared.prefs;
    exports org.jabref.logic.shared.notifications;
    exports org.jabref.logic.util;
    exports org.jabref.logic.util.io;
    exports org.jabref.logic.xmp;
    exports org.jabref.model.database;
    exports org.jabref.model.entry;
    exports org.jabref.model.strings;
    exports org.jabref.logic.protectedterms;
    exports org.jabref.logic.remote;
    exports org.jabref.logic.remote.client;
    exports org.jabref.logic.remote.server;
    exports org.jabref.logic.net.ssl;
    exports org.jabref.logic.citationstyle;
    exports org.jabref.architecture;
    exports org.jabref.logic.journals.ltwa;
    exports org.jabref.logic.shared;
    exports org.jabref.model.groups;
    exports org.jabref.model.groups.event;
    exports org.jabref.logic.preview;
    exports org.jabref.logic.pdf;
    exports org.jabref.logic.pdf.reader;
    exports org.jabref.model.database.event;
    exports org.jabref.model.entry.event;
    exports org.jabref.logic.push;
    exports org.jabref.model.search.event;
    exports org.jabref.model.search.matchers;
    exports org.jabref.model.entry.identifier;
    exports org.jabref.model.entry.types;
    exports org.jabref.logic.importer.util;
    exports org.jabref.logic.database;
    exports org.jabref.logic.externalfiles;
    exports org.jabref.logic.help;
    exports org.jabref.logic.bibtex.comparator;
    exports org.jabref.logic.groups;
    exports org.jabref.logic.layout;
    exports org.jabref.logic.openoffice.style;
    exports org.jabref.model.metadata;
    exports org.jabref.model.metadata.event;
    exports org.jabref.logic.layout.format;
    exports org.jabref.logic.auxparser;
    exports org.jabref.logic.cleanup;
    exports org.jabref.logic.relatedwork;
    exports org.jabref.logic.formatter;
    exports org.jabref.logic.importer.fetcher.citation.crossref;
    exports org.jabref.logic.importer.fetcher.citation.semanticscholar;
    exports org.jabref.logic.formatter.bibtexfields;
    exports org.jabref.model.pdf;
    exports org.jabref.logic.texparser;
    exports org.jabref.model.texparser;
    exports org.jabref.logic.importer.fetcher;
    exports org.jabref.logic.importer.fetcher.citation;
    exports org.jabref.logic.importer.fileformat.pdf;
    exports org.jabref.logic.integrity;
    exports org.jabref.logic.formatter.casechanger;
    exports org.jabref.logic.shared.exception;
    exports org.jabref.logic.importer.fetcher.isbntobibtex;
    exports org.jabref.logic.importer.fetcher.transformers;
    exports org.jabref.logic.biblog;
    exports org.jabref.model.biblog;
    exports org.jabref.model.http;
    exports org.jabref.logic.util.strings;
    exports org.jabref.model.openoffice;
    exports org.jabref.logic.openoffice;
    exports org.jabref.logic.openoffice.bst;
    exports org.jabref.logic.openoffice.csl;
    exports org.jabref.logic.openoffice.jstyle;

    exports org.jabref.logic.openoffice.frontend;
    exports org.jabref.logic.openoffice.engine;
    exports org.jabref.logic.openoffice.engine.storage;
    exports org.jabref.logic.openoffice.rangesort;
    exports org.jabref.model.openoffice.style;
    exports org.jabref.logic.openoffice.uno;
    exports org.jabref.model.openoffice.util;
    exports org.jabref.logic.importer.plaincitation;
    exports org.jabref.logic.bst;
    exports org.jabref.model.study;
    exports org.jabref.logic.shared.security;
    exports org.jabref.logic.shared.event;
    exports org.jabref.logic.citation;
    exports org.jabref.logic.crawler;
    exports org.jabref.logic.pseudonymization;
    exports org.jabref.logic.citation.repository;
    exports org.jabref.model.paging;
    exports org.jabref.logic.git;
    exports org.jabref.logic.git.conflicts;
    exports org.jabref.logic.git.io;
    exports org.jabref.logic.git.model;
    exports org.jabref.logic.git.status;
    exports org.jabref.logic.command;
    exports org.jabref.logic.git.util;
    exports org.jabref.logic.git.preferences;
    exports org.jabref.logic.icore;
    exports org.jabref.model.icore;
    exports org.jabref.logic.git.merge;
    exports org.jabref.logic.git.merge.planning;
    exports org.jabref.logic.git.merge.execution;
    exports org.jabref.model.sciteTallies;
    exports org.jabref.logic.bibtex.comparator.plausibility;
    exports org.jabref.logic.citedrive;
    exports org.jabref.logic.ocr;
    exports org.jabref.logic.lint;
    exports org.jabref.logic.lint.rule;
    exports org.jabref.logic.lint.rules;

    // region: AI
    exports org.jabref.logic.ai;
    exports org.jabref.logic.ai.chatting;
    exports org.jabref.logic.ai.util;
    exports org.jabref.logic.ai.summarization;
    exports org.jabref.logic.ai.summarization.repositories;
    exports org.jabref.logic.ai.ingestion;
    exports org.jabref.logic.ai.ingestion.logic.documentsplitting;
    exports org.jabref.logic.ai.ingestion.logic.parsing;
    exports org.jabref.logic.ai.summarization.tasks;
    exports org.jabref.logic.ai.summarization.logic.summarizationalgorithms;
    exports org.jabref.logic.ai.ingestion.repositories;
    exports org.jabref.logic.ai.ingestion.logic;
    exports org.jabref.logic.ai.chatting.tasks;
    exports org.jabref.logic.ai.preferences;
    exports org.jabref.model.ai.chatting;
    exports org.jabref.model.ai.pipeline;
    exports org.jabref.model.ai.embeddings;
    exports org.jabref.model.ai.summarization;
    exports org.jabref.model.ai.identifiers;
    exports org.jabref.model.ai.tokenization;
    exports org.jabref.model.ai.llm;
    exports org.jabref.logic.ai.chatting.util;
    exports org.jabref.logic.ai.embedding;
    exports org.jabref.logic.ai.rag.logic;
    exports org.jabref.logic.ai.ingestion.tasks.generateembeddingsforseveral;
    exports org.jabref.logic.ai.ingestion.tasks.generateembeddings;
    exports org.jabref.logic.ai.rag.util;
    exports org.jabref.logic.ai.ingestion.util;
    exports org.jabref.logic.ai.followup.tasks;
    exports org.jabref.model.ai;
    exports org.jabref.logic.ai.chatting.exporters;
    exports org.jabref.logic.ai.summarization.exporters;
    exports org.jabref.logic.ai.summarization.util;
    exports org.jabref.logic.msc;
    exports org.jabref.logic.ai.models;
    exports org.jabref.logic.git.diff;
    exports org.jabref.logic.ocr.docling;
    exports org.jabref.model.ocr.docling;
    exports org.jabref.logic.undo;
    // endregion

    requires java.base;

    requires transitive javafx.base;
    requires afterburner.fx;
    requires transitive com.tobiasdiez.easybind;

    // for java.awt.geom.Rectangle2D required by org.jabref.logic.pdf.TextExtractor
    requires java.desktop;

    // SQL
    requires java.sql;
    requires java.sql.rowset;

    // region: Logging
    requires transitive org.slf4j;
    // route all requests to java.util.logging to SLF4J (which in turn routes to tinylog in the CLI and GUI)
    requires /*runtime*/ jul.to.slf4j;
    // route all requests to log4j to SLF4J
    requires /*runtime*/ org.apache.logging.log4j.to.slf4j;
    // required by org.jabref.generators (only)
    requires /*runtime*/ org.tinylog.api.slf4j;
    requires /*runtime*/ org.tinylog.impl;
    // endregion

    // Preferences and XML
    requires java.prefs;
    requires /*runtime*/ com.fasterxml.aalto;

    // YAML
    requires org.yaml.snakeyaml;

    // region: Annotations (@PostConstruct)
    requires static jakarta.annotation;
    requires transitive jakarta.inject;
    // endregion

    // Test-only: BrowserExtensionBridgeClientTest fakes the bridge with a real loopback HttpServer.
    requires static jdk.httpserver;

    // region: data mapping
    requires jdk.xml.dom;
    requires com.google.gson;
    requires tools.jackson.databind;
    requires tools.jackson.dataformat.yaml;
    requires tools.jackson.core;
    requires transitive com.fasterxml.jackson.annotation;
    // endregion

    // region HTTP clients
    requires java.net.http;
    requires jakarta.ws.rs;
    requires transitive org.apache.httpcomponents.core5.httpcore5;
    requires transitive org.jsoup;
    requires transitive unirest.java.core;
    requires /*runtime*/ unirest.modules.gson;
    // endregion

    // region nimbusds / OAuth2
    requires json.smart;
    requires transitive oauth2.oidc.sdk;
    // endregion

    // region: SQL databases
    requires embedded.postgres;

    requires /*runtime*/ org.tukaani.xz;
    requires org.postgresql.jdbc;
    // endregion

    // region: Apache Commons and other (similar) helper libraries
    requires transitive com.google.common;
    requires java.string.similarity;
    requires transitive org.apache.commons.csv;
    requires org.apache.commons.io;
    requires org.apache.commons.lang3;
    requires org.apache.commons.text;
    // endregion

    // region: caching
    requires com.github.benmanes.caffeine;
    // endregion

    requires org.jabref.latexconv;

    requires jbibtex;
    requires transitive citeproc.java;

    requires transitive snuggletex.core;

    requires transitive org.apache.pdfbox;
    requires transitive org.apache.xmpbox;
    requires com.ibm.icu;

    requires flexmark;
    requires flexmark.util.ast;
    requires flexmark.util.data;

    requires transitive com.h2database.mvstore;

    requires java.keyring;

    // region AI
    requires transitive ai.djl.api;
    requires /*runtime*/ ai.djl.pytorch_model_zoo;
    requires ai.djl.tokenizers;
    requires jvm.openai;
    requires langchain4j;
    requires transitive langchain4j.core;
    uses ai.djl.engine.EngineProvider;
    uses ai.djl.repository.RepositoryFactory;
    uses ai.djl.repository.zoo.ZooProvider;
    uses dev.langchain4j.spi.prompt.PromptTemplateFactory;
    requires velocity.engine.core;
    // endregion

    // region: Lucene
    /*
     * In case the version is updated, please also increment {@link org.jabref.model.search.LinkedFilesConstants.VERSION} to trigger reindexing.
     */
    uses org.apache.lucene.codecs.lucene104.Lucene104Codec;
    requires org.apache.lucene.analysis.common;
    requires transitive org.apache.lucene.core;
    requires org.apache.lucene.highlighter;
    requires org.apache.lucene.queryparser;
    // endregion

    // region: appdirs
    requires net.harawata.appdirs;
    // endregion

    // region: jgit
    requires /*runtime*/ org.bouncycastle.provider;
    requires transitive org.eclipse.jgit;
    requires transitive org.eclipse.jgit.ssh.apache;
    // ssh-agent / Pageant / Windows OpenSSH agent support, discovered by ssh.apache as a service
    requires /*runtime*/ org.eclipse.jgit.ssh.apache.agent;
    uses org.eclipse.jgit.transport.SshSessionFactory;
    uses org.eclipse.jgit.lib.Signer;
    // endregion

    // region: other libraries (alphabetically)
    requires cuid;
    requires com.dd.plist;
    requires io.github.darvil.terminal.textformatter;
    requires mslinks;
    requires transitive org.antlr.antlr4.runtime;
    requires org.jooq.jool;
    requires transitive org.libreoffice.uno;
    requires transitive org.jspecify;
    // endregion
}
