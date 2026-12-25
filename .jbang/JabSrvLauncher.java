///usr/bin/env jbang "$0" "$@" ; exit $?

//DESCRIPTION jabsrv - serve BibTeX files using JabRef

//JAVA 25
//RUNTIME_OPTIONS --enable-native-access=ALL-UNNAMED

// mavenlocal is listed first so a locally built jablib (./gradlew :jablib:publishToMavenLocal)
// takes precedence over the published 6.0-SNAPSHOT - needed when testing unreleased jablib changes.
// raw is for https://github.com/unicode-org/icu/pull/2127
//REPOS mavenlocal,mavencentral,mavencentralsnapshots=https://central.sonatype.com/repository/maven-snapshots/,raw=https://raw.githubusercontent.com/JabRef/jabref/refs/heads/main/jablib/lib/

//DEPS org.jabref:jablib:6.0-SNAPSHOT

// Pin JavaFX to override afterburner.fx 2.0.0's transitive javafx-*:20 (Maven nearest-wins).
// Required because jabsrv CAYW endpoint calls Platform.startup(); mixing javafx.graphics:20 with
// a current javafx.base fails with NoClassDefFoundError: javafx/util/FXPermission (removed in javafx 25+).
//DEPS org.openjfx:javafx-base:27.0.1.1:${os.detected.jfxname}
//DEPS org.openjfx:javafx-graphics:27.0.1.1:${os.detected.jfxname}
//DEPS org.openjfx:javafx-controls:27.0.1.1:${os.detected.jfxname}
//DEPS org.openjfx:javafx-fxml:27.0.1.1:${os.detected.jfxname}

// from jabsrv-cli
//DEPS info.picocli:picocli:4.7.7

// from jabsrv
//DEPS com.fasterxml.jackson.core:jackson-annotations:2.23
//DEPS com.github.ben-manes.caffeine:caffeine:3.3.1
//DEPS com.google.guava:guava:33.8.0-jre
//DEPS com.konghq:unirest-modules-gson:4.13.1
//DEPS de.undercouch:citeproc-java:3.5.3
//DEPS info.picocli:picocli:4.7.7
//DEPS jakarta.servlet:jakarta.servlet-api:6.1.0
//DEPS jakarta.ws.rs:jakarta.ws.rs-api:4.0.0
//DEPS jakarta.validation:jakarta.validation-api:3.1.1
//DEPS net.harawata:appdirs:1.5.0
//DEPS org.apache.commons:commons-lang3:3.22.0
//DEPS org.apache.logging.log4j:log4j-to-slf4j:2.26.1
//DEPS org.bouncycastle:bcprov-jdk18on:1.87
//DEPS org.postgresql:postgresql:42.7.15
//DEPS org.slf4j:slf4j-api:2.0.20
//DEPS org.slf4j:jul-to-slf4j:2.0.20
//DEPS org.tinylog:slf4j-tinylog:2.8.1
//DEPS org.tinylog:tinylog-impl:2.8.1
//DEPS org.glassfish.grizzly:grizzly-framework:5.0.4
//DEPS org.glassfish.grizzly:grizzly-http-server:5.0.4
//DEPS org.glassfish.hk2:hk2-api:4.0.3
//DEPS org.glassfish.hk2:hk2-locator:4.0.3
//DEPS org.glassfish.hk2:hk2-utils:4.0.3
//DEPS org.glassfish.jersey.containers:jersey-container-grizzly2-http:4.0.3
//DEPS org.glassfish.jersey.core:jersey-server:4.0.3
//DEPS org.glassfish.jersey.inject:jersey-hk2:4.0.3
//DEPS org.hibernate.validator:hibernate-validator:9.2.0.Final
//DEPS org.jabref:afterburner.fx:2.0.0
//DEPS tools.jackson.core:jackson-core:3.3.1
//DEPS tools.jackson.core:jackson-databind:3.3.1
//DEPS tools.jackson.dataformat:jackson-dataformat-yaml:3.3.1
//DEPS com.nimbusds:oauth2-oidc-sdk:11.39.1
//DEPS net.minidev:json-smart:2.6.1

//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/BibEntryDTO.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/cayw/SimpleJson.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/GlobalExceptionMapper.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/GroupDTO.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/GsonFactory.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/GsonMessageBodyReader.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/GsonMessageBodyWriter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/LibraryQueryMatch.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/LibraryQueryRequest.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/LibraryQueryResponse.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/LibraryQueryResult.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/LinkedPdfFileDTO.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/dto/UncheckedFetcherException.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/JabrefMediaType.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/AbstractSrvStateManager.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/JabRefSrvStateManager.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/SrvStateManager.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/CAYWQueryParams.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/CAYWResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/CitationProperties.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/LocatorType.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/BibLatexFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/NatbibFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/MMDFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/PandocFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/TypstFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/CAYWFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/FormatterService.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/format/SimpleJsonFormatter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/CAYWEntry.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/CitationPropertiesPopup.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/IconThemeHelper.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/SearchDialog.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/SearchField.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/SearchResultContainer.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/cayw/gui/SelectedItemsContainer.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/callback/CallbackResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/command/Command.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/command/FocusCommand.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/command/OpenLibrariesCommand.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/command/CommandResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/command/SelectEntriesCommand.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/CitationsResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/LibrariesQueryResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/LibrariesResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/LibraryResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/EntriesResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/EntryResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/GroupsResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/MapResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/resources/RootResource.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/services/CitationCacheService.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/services/ServerUtils.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/CORSFilter.java
//SOURCES ../jabsrv/src/main/java/org/jabref/http/server/Server.java

// new jablib sources not yet in the 6.0-SNAPSHOT artifact
//SOURCES ../jablib/src/main/java/org/jabref/logic/importer/plaincitation/PlainCitationParserFactory.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/importer/plaincitation/DoiLookupPlainCitationParser.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/importer/plaincitation/PlainCitationParserChoice.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/UiCommand.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/citedrive/OAuthSessionRegistry.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/LibrarySearcher.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/NoOpSearchBackend.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/SearchBackend.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/SearchContext.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/inmemory/BibEntryMatchVisitor.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/inmemory/InMemoryLibrarySearcher.java
//SOURCES ../jablib/src/main/java/org/jabref/logic/search/inmemory/InMemorySearchBackend.java
//SOURCES ../jablib/src/main/java/org/jabref/model/entry/Keyword.java

//FILES tinylog.properties=../jabsrv-cli/src/main/resources/tinylog.properties

// This is the main class - directly called by JBang
//SOURCES ../jabsrv-cli/src/main/java/org/jabref/http/server/cli/ServerCli.java
