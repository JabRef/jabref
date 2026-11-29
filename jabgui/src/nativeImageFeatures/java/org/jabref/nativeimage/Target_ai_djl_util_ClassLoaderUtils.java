package org.jabref.nativeimage;

import java.nio.file.Path;

import com.oracle.svm.core.annotate.Substitute;
import com.oracle.svm.core.annotate.TargetClass;

/// Keeps the Java compiler (javac) out of the native image.
///
/// DJL can compile `.java` files that a model ships with (`ServingTranslatorFactory.findTranslator`).
/// That path calls `ToolProvider.getSystemJavaCompiler()`, so native-image includes all of `jdk.compiler`
/// (about 13,000 reachable methods) although JabRef never uses it and DJL disables it by default.
/// A native image cannot load classes compiled at runtime, so this path can never work there anyway.
@TargetClass(className = "ai.djl.util.ClassLoaderUtils")
final class Target_ai_djl_util_ClassLoaderUtils {

    @Substitute
    public static void compileJavaClass(Path dir) {
        // Unlike DJL's default, this also skips scanning for bundled .java files and the error it logs
        // when it finds some. JabRef's models ship none, and DJL_COMPILE_JAVA has no effect here.
    }
}
