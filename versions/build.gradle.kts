import org.gradle.nativeplatform.platform.internal.DefaultNativePlatform
import org.jabref.gradle.JavaFxFromPr
import org.jabref.gradle.javafxPrRepository
import org.jabref.gradle.useLibericaJdkFull

plugins {
    id("java-platform")
    id("jvm-toolchains")
}

javaPlatform {
    allowDependencies()
}

// Based on https://stackoverflow.com/questions/11235614/how-to-detect-the-current-os-from-gradle
val os = DefaultNativePlatform.getCurrentOperatingSystem()
val arch = DefaultNativePlatform.getCurrentArchitecture()

// Renovate updates the default JavaFX version from jfx-static-libs releases.
// Keep the //DEPS JavaFX pins in JournalListMvGenerator.java and LtwaListMvGenerator.java in sync.
val javafxDefault = "27.0.1.1"
// The JavaFX version can be overridden via the gradle property `javafxVersion`,
// or built from an openjdk/jfx pull request via `javafxPr` (see docs/code-howtos/index.md).
if (providers.gradleProperty("javafxPr").isPresent && useLibericaJdkFull) {
    throw GradleException(
        "Do not combine -PjavafxPr with -PuseLibericaJdkFull; bundled JavaFX would hide the PR build. " +
            "Pass -PuseLibericaJdkFull=false to test a JavaFX PR."
    )
}
val javafx = providers.gradleProperty("javafxPr").flatMap { pr ->
    providers.of(JavaFxFromPr::class) {
        parameters.pr = pr
        parameters.offline.set(gradle.startParameter.isOffline)
        parameters.repository.set(javafxPrRepository)
        parameters.macosArtifactRenameScript = rootProject.layout.projectDirectory.file("gradle/rename-javafx-macos-artifacts.py")
        if (!gradle.startParameter.isOffline) {
            parameters.javaHome = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(25) }
                .map { it.metadata.installationPath.asFile.absolutePath }
        }
    }
}.orElse(providers.gradleProperty("javafxVersion")).orElse(javafxDefault)

val lucene = "10.6.1"

val pdfbox = "3.0.8"

// Pinned instead of the dev.jbang plugin default "latest": a PATH miss would otherwise fetch
// https://www.jbang.dev/releases/latest/download/version.txt (10 s timeout, no retries).
val jbang = "0.145.0"
extra["jbangVersion"] = jbang

dependencies {
    api(platform("ai.djl:bom:0.41.0"))
    api(platform("com.konghq:unirest-java-bom:4.14.0"))
    api(platform("com.squareup.okhttp3:okhttp-bom:5.5.1"))
    api(platform("dev.langchain4j:langchain4j-bom:1.25.0"))
    api(enforcedPlatform("io.zonky.test.postgres:embedded-postgres-binaries-bom:19.0.0"))
    api(platform("org.junit:junit-bom:6.1.3"))
    api(platform("org.glassfish.grizzly:grizzly-bom:5.0.4"))
    api(platform("org.glassfish.hk2:hk2-bom:4.0.3"))
    api(platform("org.glassfish.jersey:jersey-bom:4.0.3"))
    api(platform("org.kordamp.ikonli:ikonli-bom:12.4.0"))
    api(platform("org.slf4j:slf4j-bom:2.0.20"))
    api(platform("tools.jackson:jackson-bom:3.3.1"))
}

configurations.named("api") {
    // With -PuseLibericaJdkFull=true, no org.openjfx:* dependency is requested (see
    // org.jabref.gradle.base.dependency-rules.gradle.kts), so these JavaFX version pins stay inert.
    dependencyConstraints.addAllLater(javafx.map { version ->
        listOf("javafx-base", "javafx-controls", "javafx-fxml", "javafx-graphics", "javafx-swing", "jfx-incubator-input", "jfx-incubator-richtext")
            .map { project.dependencies.constraints.create("org.openjfx:$it:$version") }
    })
}

dependencies.constraints {
    api("cc.jilt:jilt:1.9.2")

    api("com.dlsc.gemsfx:gemsfx:4.21.0")
    api("com.dlsc.unitfx:unitfx:1.0.10")
    api("com.dlsc.pdfviewfx:pdfviewfx:3.6.2")
    api("com.ibm.icu:icu4j:72.0.1!!")
    api("com.fasterxml:aalto-xml:1.4.0")
    api("org.eclipse.lsp4j:org.eclipse.lsp4j:1.0.0")
    api("org.eclipse.lsp4j:org.eclipse.lsp4j.websocket.jakarta:1.0.0")
    api("com.github.ben-manes.caffeine:caffeine:3.3.1")
    api("com.github.javakeyring:java-keyring:1.0.4")
    api("com.github.javaparser:javaparser-core:3.29.0")
    api("com.github.javaparser:javaparser-symbol-solver-core:3.29.0")
    api("com.github.sialcasa.mvvmFX:mvvmfx-validation:f195849ca9") //jitpack
    api("com.google.errorprone:error_prone_core:2.54.0")
    api("com.google.guava:guava:33.8.0-jre")
    api("com.googlecode.plist:dd-plist:1.32.0")
    api("com.h2database:h2-mvstore:2.6.260")
    api("com.knuddels:jtokkit:1.1.0")
    api("com.nimbusds:oauth2-oidc-sdk:11.39.1")
    api("com.nimbusds:nimbus-jose-jwt:10.11.1")
    api("com.squareup.okio:okio-jvm:3.19.0")
    api("com.squareup.retrofit2:retrofit:3.0.0")
    api("com.tngtech.archunit:archunit:1.5.1")
    api("com.tngtech.archunit:archunit-junit5-api:1.5.1")
    api("com.tngtech.archunit:archunit-junit5-engine:1.5.1")
    api("com.uber.nullaway:nullaway:0.14.4")
    api("com.vladsch.flexmark:flexmark:0.64.8")
    api("com.vladsch.flexmark:flexmark-ext-tables:0.64.8")
    api("com.vladsch.flexmark:flexmark-html2md-converter:0.64.8")
    api("commons-io:commons-io:2.22.0")
    api("commons-logging:commons-logging:1.4.0")
    api("de.rototor.snuggletex:snuggletex-core:1.3.0")
    api("de.rototor.snuggletex:snuggletex-jeuclid:1.3.0")
    api("one.jpro:jmemorybuddy:0.6.0")
    api("de.saxsys:mvvmfx:1.8.0")
    api("de.undercouch:citeproc-java:3.5.3")
    api("info.debatty:java-string-similarity:2.0.0")
    api("info.picocli:picocli-codegen:4.7.7")
    api("info.picocli:picocli:4.7.7")
    api("io.github.darvil82:terminal-text-formatter:2.3.0c")
    api("io.github.classgraph:classgraph:6.0.4")
    api("io.github.java-diff-utils:java-diff-utils:4.18")
    api("io.github.kusoroadeolu:veneer:1.3.3")
    api("io.github.stefanbratanov:jvm-openai:0.11.0")
    api("io.github.thibaultmeyer:cuid:2.0.5")
    api("io.zonky.test.postgres:embedded-postgres-binaries-darwin-arm64v8")
    api("io.zonky.test.postgres:embedded-postgres-binaries-linux-arm64v8")
    api("io.zonky.test:embedded-postgres:2.2.3")
    api("jakarta.annotation:jakarta.annotation-api:3.0.0")
    api("jakarta.inject:jakarta.inject-api:2.0.1")
    api("jakarta.validation:jakarta.validation-api:3.1.1")
    api("jakarta.ws.rs:jakarta.ws.rs-api:4.0.0")
    api("net.bytebuddy:byte-buddy:1.18.17")
    api("net.harawata:appdirs:1.5.0")
    api("net.java.dev.jna:jna-jpms:5.19.1")
    api("net.java.dev.jna:jna-platform:5.19.1")
    api("net.ltgt.errorprone:net.ltgt.errorprone.gradle.plugin:4.3.0")
    api("net.ltgt.nullaway:nullaway:2.3.0")
    api("net.minidev:json-smart:2.6.1")
    api("org.antlr:antlr4-runtime:4.13.2")
    api("org.antlr:antlr4:4.13.2")
    api("org.apache.commons:commons-csv:1.14.1")
    api("org.apache.commons:commons-lang3:3.22.0")
    api("org.apache.commons:commons-text:1.15.0")
    api("org.apache.httpcomponents.core5:httpcore5:5.5.1")
    api("org.apache.httpcomponents.client5:httpclient5:5.7")
    api("org.apache.logging.log4j:log4j-to-slf4j:2.26.1")
    api("org.apache.lucene:lucene-analysis-common:$lucene")
    api("org.apache.lucene:lucene-core:$lucene")
    api("org.apache.lucene:lucene-highlighter:$lucene")
    api("org.apache.lucene:lucene-queries:$lucene")
    api("org.apache.lucene:lucene-queryparser:$lucene")
    api("org.apache.pdfbox:fontbox:$pdfbox")
    api("org.apache.pdfbox:pdfbox:$pdfbox")
    api("org.apache.pdfbox:xmpbox:$pdfbox")
    api("org.apache.velocity:velocity-engine-core:2.5")
    api("org.bouncycastle:bcprov-jdk18on:1.87")
    api("org.controlsfx:controlsfx:11.2.7")
    api("org.eclipse.jgit:org.eclipse.jgit:8.0.0.202612020050-r")
    api("org.eclipse.jgit:org.eclipse.jgit.ssh.apache:8.0.0.202612020050-r")
    api("org.eclipse.jgit:org.eclipse.jgit.ssh.apache.agent:8.0.0.202612020050-r")
    api("org.glassfish.jaxb:jaxb-runtime:4.0.10")
    api("org.graalvm.sdk:nativeimage:25.6.5.1")
    api("org.graalvm.nativeimage:svm:25.0.5.1")
    api("org.hamcrest:hamcrest:3.0")
    api("org.hibernate.validator:hibernate-validator:9.2.0.Final")
    api("org.hisp.dhis:json-tree:1.15.0")
    api("org.jabref:afterburner.fx:2.0.0")
    api("org.jabref:easybind:2.3.0")
    api("org.jabref:html-to-node:0.3.0")
    api("org.jabref:latex-conv:0.1.0")
    api("org.jabref:mslinks:1.2.1")
    api("org.jetbrains:annotations:26.1.0")
    api("org.jetbrains.kotlin:kotlin-stdlib-jdk8:2.5.0")
    api("org.jooq:jool:0.9.16")
    api("org.jsoup:jsoup:1.24.1")
    api("org.jspecify:jspecify:1.0.1")
    api("org.libreoffice:libreoffice:26.2.2")
    api("org.libreoffice:unoloader:26.2.2")
    api("org.mockito:mockito-core:5.25.0")
    api("org.ow2.asm:asm:9.11.1")
    api("org.postgresql:postgresql:42.7.15")
    api("org.tinylog:slf4j-tinylog:2.8.1")
    api("org.tinylog:tinylog-api:2.8.1")
    api("org.tinylog:tinylog-impl:2.8.1")
    api("org.xmlunit:xmlunit-core:2.14.1")
    api("org.xmlunit:xmlunit-matchers:2.14.1")
    api("org.yaml:snakeyaml:2.7")
    api("tech.units:indriya:2.2.4")
    api("tools.maran:svg:1.0.1")
    api("tools.maran:svg-materialdesign:1.0.2")
    api("tools.maran:svgnode:2.1.1")
    api("us.hebi.graalvm:jfx-static-feature:1.5")
    // Static libraries work only with the exact JavaFX version they were built from. There is no release for 27.0.1.1
    // yet, so native builds of jabgui need -PjavafxVersion=27.0.1 (27.0.1-1 is a patch release for JavaFX 27.0.1).
    api("us.hebi.graalvm:jfx-static-libs:27.0.1-1")
}
