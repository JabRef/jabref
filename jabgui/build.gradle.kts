import java.awt.Image as AwtImage
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import org.graalvm.buildtools.gradle.tasks.BuildNativeImageTask
import org.gradlex.javamodule.packaging.tasks.Jpackage
import org.jabref.gradle.EmbeddedPostgresBinaries
import org.jabref.gradle.VerifyJpackageJavaOptions
import org.jabref.gradle.jdkVendor
import org.jabref.gradle.useLibericaJdkFull

plugins {
    id("org.jabref.gradle.module")
    id("org.jabref.gradle.feature.shadowjar")
    id("org.jabref.gradle.feature.nativecompile")
    id("application")

    // Do not activate; causes issues with the modularity plugin (no tests found etc)
    // id("com.redock.classpathtofile") version "0.1.0"
}

group = "org.jabref"
version = providers.gradleProperty("projVersion")
    .orElse(providers.environmentVariable("VERSION"))
    .orElse("100.0.0")
    .get()

testModuleInfo {
    requires("org.jabref.testsupport")

    // Local HTTP stub server for tests exercising download code hermetically
    requires("jdk.httpserver")

    requires("com.github.javaparser.core")
    requires("org.junit.jupiter.api")
    requires("org.junit.jupiter.params")
    requires("org.mockito")

    // Reachability assertions (JMemoryBuddy)
    requires("one.jpro.jmemorybuddy")

    requires("com.tngtech.archunit")
    requires("com.tngtech.archunit.junit5.api")

    runtimeOnly("com.tngtech.archunit.junit5.engine")

    requires("org.apache.lucene.core")
}

tasks.named<Test>("test") {
    // The full suite's ArchUnit import can exhaust the default test worker heap.
    maxHeapSize = "1g"

    if (project.hasProperty("crossrefProfile")) {
        include("**/MainTableCrossrefPerformanceTest.class")
        maxHeapSize = "4g"
        maxParallelForks = 1
        systemProperty("crossrefProfile", "true")
        outputs.upToDateWhen { false }
        outputs.cacheIf { false }
        testLogging.showStandardStreams = true
    }
    if (project.hasProperty("sharedDatabaseProfile")) {
        maxHeapSize = "4g"
        systemProperty("sharedDatabaseProfile", "true")
        jvmArgs("-XX:StartFlightRecording=filename=/tmp/group-tree-shared-database-profile.jfr,settings=profile,dumponexit=true")
    }
    if (project.hasProperty("groupHighlightPerformance")) {
        maxHeapSize = "4g"
        systemProperty("groupHighlightPerformance", "true")
    }
}

// Opt-in (-PuseLibericaJdkFull=true): JavaFX comes from the JDK (e.g. Liberica Full), not from patched Maven jars.
// The per-module opens/exports declared in org.jabref.gradle.base.dependency-rules.gradle.kts (javafx.base,
// javafx.fxml, javafx.graphics, javafx.controls) are then lost and must be re-applied as JVM args here.
// Qualified opens keep their original target module; unqualified opens/exports are reproduced for the
// JabRef application module plus ALL-UNNAMED. If a runtime InaccessibleObjectException names another reader
// module, append it (comma-separated) to the corresponding entry. (Flag: org.jabref.gradle.Toolchains)
val useLibericaJdkFullJvmArgs = if (useLibericaJdkFull) listOf(
    // javafx.base
    "--add-exports", "javafx.base/com.sun.javafx.event=org.jabref,ALL-UNNAMED",
    "--add-opens", "javafx.base/javafx.collections=org.jabref,ALL-UNNAMED",
    "--add-opens", "javafx.base/javafx.collections.transformation=org.jabref,ALL-UNNAMED",
    "--add-opens", "javafx.base/com.sun.javafx.beans=net.bytebuddy",
    // javafx.fxml
    "--add-opens", "javafx.fxml/javafx.fxml=org.jabref.jablib",
    // javafx.graphics
    "--add-exports", "javafx.graphics/com.sun.javafx.scene=org.jabref,ALL-UNNAMED",
    "--add-opens", "javafx.graphics/javafx.scene=org.controlsfx.controls",
    // javafx.controls
    "--add-opens", "javafx.controls/javafx.scene.control=org.jabref,ALL-UNNAMED",
    "--add-opens", "javafx.controls/javafx.scene.control.cell=org.jabref,ALL-UNNAMED",
    "--add-opens", "javafx.controls/javafx.scene.control.skin=org.jabref,ALL-UNNAMED",
    "--add-exports", "javafx.controls/com.sun.javafx.scene.control=org.jabref,ALL-UNNAMED"
) else emptyList()

// Compile-time counterpart of the JavaFX --add-exports above. When JavaFX is patched Maven jars, those
// internal com.sun.javafx.* packages are exported via the metadata patches in dependency-rules; when JavaFX
// comes from the JDK those patches are inert, so javac needs the exports too. Only the exports are required
// at compile time (--add-opens is reflection-only and applies at runtime via the JVM args above).
val useLibericaJdkFullCompilerArgs = if (useLibericaJdkFull) listOf(
    "--add-exports", "javafx.base/com.sun.javafx.event=org.jabref",
    "--add-exports", "javafx.graphics/com.sun.javafx.scene=org.jabref",
    "--add-exports", "javafx.controls/com.sun.javafx.scene.control=org.jabref"
) else emptyList()

tasks.named<JavaCompile>("compileJava") {
    options.compilerArgs.addAll(useLibericaJdkFullCompilerArgs)
}

val embeddedPostgresHostBinary = EmbeddedPostgresBinaries.forHost(
    providers.systemProperty("os.name").get(),
    providers.systemProperty("os.arch").get()
)

dependencies {
    embeddedPostgresHostBinary?.let { runtimeOnly(javaModuleDependencies.ga(it.moduleName)) }
}

// OpenJ9 (IBM Semeru, -Pjdk=IBM/openj9) only: also cache application classes in the per-user shared
// classes cache (default location, e.g. ~/.cache/javasharedresources). Without this OpenJ9 starts
// noticeably slower than HotSpot; with it warm startup beats HotSpot (jabref-koppor#729).
// "nonfatal" keeps JabRef starting when the cache cannot be created or opened. The vendor guard is
// required: HotSpot refuses to start on unrecognized -X options.
val openJ9JvmArgs = if (jdkVendor == JvmVendorSpec.IBM) listOf(
    "-Xshareclasses:name=jabref,nonfatal",
    "-Xscmx256m"
) else emptyList()

application {
    mainClass= "org.jabref.Launcher"

    applicationDefaultJvmArgs = useLibericaJdkFullJvmArgs + openJ9JvmArgs + listOf(
        "--add-modules", "jdk.incubator.vector",
        "--enable-native-access=ai.djl.tokenizers,ai.djl.pytorch_engine,com.sun.jna,javafx.graphics,org.apache.lucene.core,jkeychain",

        "--add-opens", "java.base/java.nio=org.apache.pdfbox.io",
        // https://github.com/uncomplicate/neanderthal/issues/55
        "--add-opens", "java.base/jdk.internal.ref=org.apache.pdfbox.io",

        // Enable JEP 450: Compact Object Headers
        "-XX:+UnlockExperimentalVMOptions", "-XX:+UseCompactObjectHeaders",

        "-XX:+UseStringDeduplication"

        // Default garbage collector (G1) is sufficient
        // More information: https://learn.microsoft.com/en-us/azure/developer/java/containers/overview#understand-jvm-default-ergonomics
        // "-XX:+UseZGC", "-XX:+ZUncommit"
        // "-XX:+UseG1GC"
    )
}

tasks.named<JavaExec>("run") {
    // "assert" statements in the code should activated when running using gradle
    enableAssertions = true
    jvmArgs(application.applicationDefaultJvmArgs)
    embeddedPostgresHostBinary?.let { jvmArgs("--add-modules", it.moduleName) }
}

// These modules need to be present in every jpackage runtime image. Keeping them named separately
// avoids mixing shared image requirements with target-specific embedded Postgres binaries.
val sharedJpackageImageModules = listOf("jdk.incubator.vector")

val embeddedPostgresBinaryByJpackageTask = mapOf(
    "jpackageUbuntu-22.04" to EmbeddedPostgresBinaries.linuxAmd64,
    "jpackageUbuntu-22.04-arm" to EmbeddedPostgresBinaries.linuxArm64,
    "jpackageMacos-15-intel" to EmbeddedPostgresBinaries.macosAmd64,
    "jpackageMacos-15" to EmbeddedPostgresBinaries.macosArm64,
    "jpackageWindows-latest" to EmbeddedPostgresBinaries.windowsAmd64
)

val embeddedPostgresDependencyByTarget = mapOf(
    "ubuntu-22.04" to EmbeddedPostgresBinaries.linuxAmd64,
    "ubuntu-22.04-arm" to EmbeddedPostgresBinaries.linuxArm64,
    "macos-15-intel" to EmbeddedPostgresBinaries.macosAmd64,
    "macos-15" to EmbeddedPostgresBinaries.macosArm64,
    "windows-latest" to EmbeddedPostgresBinaries.windowsAmd64
)

// Browser-extension fulltext bridge (../browser-bridge). A native-messaging host
// shipped as source — Python on Linux/macOS, PowerShell on Windows — so jpackage
// just bundles the script(s) into the image, exactly like buildres/*/jabrefHost.py.
// No build step, no GraalVM/JBang/mise.
val browserBridgeDir = rootProject.layout.projectDirectory.dir("browser-bridge")
val browserBridgeScripts =
    if (System.getProperty("os.name").lowercase().contains("win"))
        listOf("jabext_host.ps1", "jabext_host.bat")
    else
        listOf("jabext_host.py")
// Target resources are copied into `Contents/` on macOS, but additional files have to live in
// `Contents/Resources/`: the native-messaging manifests point there, next to jabrefHost.py.
val browserBridgeMacosResources = tasks.register<Sync>("browserBridgeMacosResources") {
    into(layout.buildDirectory.dir("browser-bridge-macos"))
    from(browserBridgeDir) {
        include(browserBridgeScripts)
        into("Resources")
    }
}

// Below should eventually replace the 'jlink {}' and doLast-copy configurations above
javaModulePackaging {
    verbose = true
    // The packaging plugin appends the target OS directory to this path.
    jpackageResources = layout.projectDirectory.dir("buildres")

    applicationName = "JabRef"
    applicationDescription = "JabRef is an open source bibliography reference manager. Simplifies reference management and literature organization for academic researchers by leveraging BibTeX, native file format for LaTeX."
    vendor = "JabRef e.V."

    addModules.addAll(sharedJpackageImageModules)

    // general jLinkOptions are set in org.jabref.gradle.base.targets.gradle.kts
    jlinkOptions.addAll("--launcher", "JabRef=org.jabref/org.jabref.Launcher")
    targetsWithOs("windows") {
        appImageOptions.addAll(
            // Generic options, but different for each target
            "--icon", "$projectDir\\buildres\\windows\\JabRef.ico",
        )
        options.addAll(
            // Needs to be listed everyhwere, because of https://github.com/gradlex-org/java-module-packaging/issues/104
            "--license-file", "$projectDir/buildres/LICENSE_with_Privacy.md",

            // The two-step packaging (app-image, then deb/rpm/msi from it) does not pass these on.
            // Without "--name", jpackage silently ignores "--file-associations".
            // https://github.com/JabRef/jabref/issues/17006
            "--name", applicationName.get(),
            "--description", applicationDescription.get(),
            "--vendor", vendor.get(),

            // Generic options, but different for each target
            "--icon", "$projectDir\\buildres\\windows\\JabRef.ico",
            "--file-associations", "$projectDir\\buildres\\windows\\bibtexAssociations.properties",
            "--resource-dir", layout.projectDirectory.dir("buildres").dir("windows").asFile.absolutePath,

            // Target-speccific options
            "--win-upgrade-uuid", "d636b4ee-6f10-451e-bf57-c89656780e36",
            "--win-dir-chooser",
            "--win-shortcut",
            "--win-menu",
            "--win-menu-group", "JabRef"
        )
        targetResources.from(layout.projectDirectory.dir("buildres/windows").asFileTree.matching {
            include("jabref-firefox.json")
            include("jabref-chrome.json")
            include("jabext-firefox.json")
            include("jabext-chrome.json")
            include("JabRefHost.bat")
            include("JabRefHost.ps1")
            include("JabRefTopBanner.bmp")
            include("JabRef.VisualElementsManifest.xml")
        })
        targetResources.from(browserBridgeDir.asFileTree.matching { browserBridgeScripts.forEach { include(it) } })
    }
    targetsWithOs("linux") {
        appImageOptions.addAll(
            // Generic options, but different for each target
            "--icon", "$projectDir/buildres/linux/JabRef.png",
        )
        options.addAll(
            // Needs to be listed everyhwere, because of https://github.com/gradlex-org/java-module-packaging/issues/104
            "--license-file", "$projectDir/buildres/LICENSE_with_Privacy.md",

            // The two-step packaging (app-image, then deb/rpm/msi from it) does not pass these on.
            // Without "--name", jpackage silently ignores "--file-associations".
            // https://github.com/JabRef/jabref/issues/17006
            "--name", applicationName.get(),
            "--description", applicationDescription.get(),
            "--vendor", vendor.get(),

            // Generic options, but different for each target
            "--icon", "$projectDir/buildres/linux/JabRef.png",
            "--file-associations", "$projectDir/buildres/linux/bibtexAssociations.properties",
            "--resource-dir", layout.projectDirectory.dir("buildres").dir("linux").asFile.absolutePath,

            // Target-speccific options
            "--linux-menu-group", "Office",
            // "--linux-rpm-license-type", "MIT", // We currently package for Ubuntu only, which uses deb, not rpm
            "--linux-shortcut"
        )
        targetResources.from(layout.projectDirectory.dir("buildres/linux").asFileTree.matching {
            include("native-messaging-host/**")
            include("jabrefHost.py")
        })
        targetResources.from(browserBridgeDir.asFileTree.matching { browserBridgeScripts.forEach { include(it) } })
    }
    targetsWithOs("macos") {
        options.addAll(
            // Needs to be listed everyhwere, because of https://github.com/gradlex-org/java-module-packaging/issues/104
            "--license-file", "$projectDir/buildres/LICENSE_with_Privacy.md",

            "--file-associations", "$projectDir/buildres/macos/bibtexAssociations.properties",
            "--resource-dir", layout.projectDirectory.dir("buildres").dir("macos").asFile.absolutePath,

            // Target-speccific options
            "--mac-package-identifier", "org.jabref",
            "--mac-package-name", "JabRef"
        )
        if (providers.environmentVariable("OSXCERT").map { it == "true" }.orNull ?: false) {
            options.addAll(
                "--mac-sign",
                "--mac-signing-key-user-name", "JabRef e.V. (6792V39SK3)",
                "--mac-package-signing-prefix", "org.jabref.",
            )
        }
        targetResources.from(layout.projectDirectory.dir("buildres/macos").asFileTree.matching {
            include("Resources/**")
        })
        targetResources.from(browserBridgeMacosResources)
    }
}

dependencies {
    embeddedPostgresDependencyByTarget.forEach { (target, binary) ->
        add("${target}RuntimeClasspath", javaModuleDependencies.ga(binary.moduleName))
    }
}

embeddedPostgresHostBinary?.let { hostBinary ->
    embeddedPostgresDependencyByTarget
        .filterValues { it != hostBinary }
        .forEach { (target, _) ->
            configurations.named("${target}RuntimeClasspath") {
                exclude(mapOf(
                    "group" to "io.zonky.test.postgres",
                    "module" to hostBinary.artifactName
                ))
            }
        }
}

embeddedPostgresBinaryByJpackageTask.forEach { (taskName, binary) ->
    tasks.named<Jpackage>(taskName) {
        // Include the platform-specific Postgres binary module in the jlink runtime image.
        addModules.add(binary.moduleName)
        // Resolve the module when the packaged launcher starts so the binary resource is discoverable.
        // add will simply replace the existing args!
        javaOptions.set(application.applicationDefaultJvmArgs + "--add-modules=${binary.moduleName}")
        addModules.addAll(sharedJpackageImageModules)
    }
}

val verifyJpackageJavaOptions = tasks.register<VerifyJpackageJavaOptions>("verifyJpackageJavaOptions") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    description = "Verifies that packaged launchers retain application JVM options"
    mismatches.set(embeddedPostgresBinaryByJpackageTask.mapNotNull { (taskName, binary) ->
        val actualOptions = tasks.named<Jpackage>(taskName).get().javaOptions.get()
        val expectedOptions = application.applicationDefaultJvmArgs + "--add-modules=${binary.moduleName}"
        if (actualOptions == expectedOptions) {
            null
        } else {
            "$taskName expected $expectedOptions, but got $actualOptions"
        }
    })
}

tasks.named("check") {
    dependsOn(verifyJpackageJavaOptions)
}

tasks.test {
    systemProperty("glass.platform", "Headless")
    systemProperty("prism.order", "sw")

    useJUnitPlatform {
        excludeTags("ExternalServicesTest")
    }

    jvmArgs = listOf(
        "-javaagent:${configurations.mockitoAgent.get().asPath}",

        "--add-opens", "java.base/jdk.internal.ref=org.apache.pdfbox.io",
        "--add-opens", "java.base/java.nio=org.apache.pdfbox.io",
        "--enable-native-access=javafx.graphics,com.sun.jna,org.apache.lucene.core"

        // "--add-reads", "org.mockito=java.prefs",
        // "--add-reads", "org.jabref=wiremock"
    ) + useLibericaJdkFullJvmArgs

    maxParallelForks = 1
}

val testSourceSet = sourceSets.test.get()

tasks.register<Test>("externalServicesTest") {
    group = LifecycleBasePlugin.VERIFICATION_GROUP
    testClassesDirs = testSourceSet.output.classesDirs
    classpath = testSourceSet.runtimeClasspath
    useJUnitPlatform {
        includeTags("ExternalServicesTest")
    }
    systemProperty("glass.platform", "Headless")
    systemProperty("prism.order", "sw")
    jvmArgs = listOf(
        "-javaagent:${configurations.mockitoAgent.get().asPath}",
        "--add-opens", "java.base/jdk.internal.ref=org.apache.pdfbox.io",
        "--add-opens", "java.base/java.nio=org.apache.pdfbox.io",
        "--enable-native-access=javafx.graphics,com.sun.jna"
    ) + useLibericaJdkFullJvmArgs
    maxParallelForks = 1
}

// region community themes
// themes.jabref.org is a submodule and holds every theme, JabRef's own included. Its two-scheme themes
// (directly below themes/<Name>/) are bundled flat under org/jabref/gui/theme/themes.jabref.org/; ThemePreset
// lists every bundled file and ThemePresetTest fails when the two differ, so a submodule bump that
// brings a new theme ends up either as a new constant or as an exclude below. DarkTheme/ and
// LightTheme/ hold single-scheme themes, which cannot follow the color scheme.
val themesJabRefOrgDir = layout.projectDirectory.dir("src/main/themes.jabref.org/themes")
// Left out on purpose: the grey-text variants of Dino Girl's themes read worse than their
// contrast-text twins, and the jabrefdark/jabreflight pair is JabRef's own look.
val themesLeftOut = listOf("**/*-greytext*", "**/jabrefdark-jabreflight-*")
tasks.processResources {
    // Without this the themes would be missing from the jar and JabRef would only notice when the user
    // picks one. The other submodules fail the build the same way, just with Gradle's own wording.
    val themesDirectory = themesJabRefOrgDir.asFile
    doFirst {
        if (themesDirectory.list().isNullOrEmpty()) {
            throw GradleException("$themesDirectory is empty. Run: git submodule update --init")
        }
    }
    from(themesJabRefOrgDir) {
        include("*/*.css")
        exclude("DarkTheme/**", "LightTheme/**")
        exclude(themesLeftOut)
        // `path` is relative to the task's destination, so the target directory is part of it.
        eachFile { path = "org/jabref/gui/theme/themes.jabref.org/$name" }
        includeEmptyDirs = false
    }
}

// The theme previews shown in the preferences: the screenshots themes.jabref.org keeps next to each
// theme, scaled down so they add well under 1 MB.
val generateThemePreviews = tasks.register("generateThemePreviews") {
    group = "JabRef"
    description = "Scales the theme screenshots down to preview size"
    val screenshots = fileTree(themesJabRefOrgDir) {
        include("*/*.png")
        exclude("DarkTheme/**", "LightTheme/**")
        exclude(themesLeftOut)
    }
    val targetRoot = layout.buildDirectory.dir("generated/resources/theme-previews").get().asFile
    val targetDir = targetRoot.resolve("org/jabref/gui/theme/preview")
    val previewWidth = 400
    inputs.files(screenshots)
    outputs.dir(targetRoot)
    doLast {
        targetDir.deleteRecursively()
        targetDir.mkdirs()
        screenshots.files.forEach { png ->
            val image = ImageIO.read(png)
            val height = image.height * previewWidth / image.width
            val scaled = BufferedImage(previewWidth, height, BufferedImage.TYPE_INT_RGB)
            val graphics = scaled.createGraphics()
            graphics.drawImage(image.getScaledInstance(previewWidth, height, AwtImage.SCALE_SMOOTH), 0, 0, null)
            graphics.dispose()
            ImageIO.write(scaled, "png", targetDir.resolve(png.name))
        }
    }
}
sourceSets["main"].resources.srcDir(generateThemePreviews)
// endregion

// Release StaticFX libraries cannot represent the native code of an OpenJFX PR.
tasks.withType<BuildNativeImageTask>().configureEach {
    if (providers.gradleProperty("javafxPr").isPresent) {
        throw GradleException(
            "GUI native-image builds do not support -PjavafxPr: matching PR-built StaticFX libraries are unavailable. " +
                "Remove -PjavafxPr for native-image builds, or use :jabgui:run to test the PR on the JVM."
        )
    }
}

// StaticFX (https://github.com/HebiRobotics/jfx-static-feature): JavaFX metadata, static libraries and Feature.
// Only on the native-image classpath, so the JVM module path stays unchanged.
val nativeImageOnly = configurations.create("nativeImageOnly")
dependencies {
    nativeImageOnly(platform(project(":versions")))
    nativeImageOnly("us.hebi.graalvm:jfx-static-libs")
    nativeImageOnly("us.hebi.graalvm:jfx-static-feature")
}

val nativeImageFeatures = sourceSets.create("nativeImageFeatures")
dependencies {
    "nativeImageFeaturesCompileOnly"("org.graalvm.sdk:nativeimage")
    "nativeImageFeaturesCompileOnly"("org.jspecify:jspecify")
    // @TargetClass/@Substitute, used to keep javac out of the native image (see Target_ai_djl_util_ClassLoaderUtils)
    "nativeImageFeaturesCompileOnly"("org.graalvm.nativeimage:svm")
}

graalvmNative {
    binaries {
        named("main") {
            classpath(nativeImageOnly, nativeImageFeatures.output)
            buildArgs.add("--features=org.jabref.nativeimage.JabRefViewsFeature")
            // The substitution annotations live in a package the native-image builder does not export
            buildArgs.add("--add-exports=org.graalvm.nativeimage.builder/com.oracle.svm.core.annotate=ALL-UNNAMED")
            // Lucene closes its memory-mapped index files with Arena.ofShared, which native image disables by default
            buildArgs.add("-H:+SharedArenaSupport")
            imageName.set("jabref")
            mainClass.set("org.jabref.Launcher")
            resources {
                includedPatterns.add(".*\\.fxml$")
                includedPatterns.add(".*\\.css$")
                includedPatterns.add("build\\.properties")
                includedPatterns.add("org/jabref/gui/theme/preview/.*\\.png$")
            }
        }
    }
}
