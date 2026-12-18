package org.jabref.logic.importer.util;

import java.io.Reader;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.stream.Stream;

import javax.xml.XMLConstants;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import javax.xml.transform.TransformerConfigurationException;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.TransformerFactoryConfigurationError;

import org.jabref.logic.util.io.XmlParserFactory;

import org.jspecify.annotations.NullMarked;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;

class MathMLParserTest {
    private static XMLInputFactory xmlInputFactory;

    @BeforeAll
    static void setUp() {
        xmlInputFactory = XMLInputFactory.newInstance();
        xmlInputFactory.setProperty(XMLInputFactory.IS_COALESCING, true);
    }

    // [utest->req~import.xml-input-resources~1]
    @ParameterizedTest
    @MethodSource("tests")
    void parserConvertsMathMLIntoLatex(String expected, String input) throws XMLStreamException {
        XMLStreamReader reader = xmlInputFactory.createXMLStreamReader(Reader.of(input));
        assertEquals(expected, MathMLParser.parse(reader));
    }

    @Test
    void unavailableTransformerProviderDisablesConversion() {
        assertNull(MathMLParser.createTemplates("/xslt/mathml_latex/mmltex.xsl", () -> {
            throw new TransformerFactoryConfigurationError("Unavailable provider");
        }));
    }

    @Test
    void missingRootStylesheetDisablesConversionWithoutFailingInitialization() {
        assertNull(MathMLParser.createTemplates("/xslt/mathml_latex/missing-root.xsl"));
        assertNull(MathMLParser.createTemplates("/xslt/mathml_latex/missing-root.xsl"));
    }

    @Test
    void missingIncludedStylesheetDisablesConversion() {
        try (var parser = mockStatic(MathMLParser.class, CALLS_REAL_METHODS)) {
            parser.when(() -> MathMLParser.readStylesheet("/xslt/mathml_latex/tokens.xsl"))
                  .thenThrow(new TransformerException("Bundled MathML stylesheet is missing"));

            assertNull(MathMLParser.createTemplates("/xslt/mathml_latex/mmltex.xsl"));
            parser.verify(() -> MathMLParser.readStylesheet("/xslt/mathml_latex/tokens.xsl"));
        }
    }

    @Test
    void unsupportedSecureProcessingDisablesTransformation() throws TransformerConfigurationException {
        TransformerFactory factory = mock(TestTransformerFactory.class);
        doThrow(new TransformerConfigurationException("Unsupported secure processing"))
                .when(factory).setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);

        assertEquals(Optional.empty(), MathMLParser.createTransformerFactory(factory));
    }

    @ParameterizedTest
    @ValueSource(strings = {XMLConstants.ACCESS_EXTERNAL_DTD, XMLConstants.ACCESS_EXTERNAL_STYLESHEET})
    void unsupportedExternalAccessRestrictionDisablesTransformation(String attribute) {
        TransformerFactory factory = mock(TestTransformerFactory.class);
        doThrow(new IllegalArgumentException("Unsupported external access restriction"))
                .when(factory).setAttribute(attribute, "");

        assertEquals(Optional.empty(), MathMLParser.createTransformerFactory(factory));
    }

    @ParameterizedTest
    @ValueSource(strings = {"file:///etc/passwd", "https://example.com/stylesheet.xsl", "../other.xsl"})
    void transformationRejectsUnbundledStylesheets(String href) {
        TransformerFactory factory = MathMLParser.createTransformerFactory(TransformerFactory.newInstance()).orElseThrow();

        assertThrows(TransformerException.class, () -> factory.getURIResolver().resolve(href, ""));
    }

    @Test
    void compiledStylesheetsSupportConcurrentConversions() throws InterruptedException, ExecutionException {
        Callable<String> conversion = () -> {
            XMLStreamReader reader = XmlParserFactory.createInputFactory().createXMLStreamReader(Reader.of(
                    "<math xmlns=\"http://www.w3.org/1998/Math/MathML\"><mi>x</mi></math>"));
            try {
                return MathMLParser.parse(reader);
            } finally {
                reader.close();
            }
        };
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (var result : executor.invokeAll(List.of(conversion, conversion, conversion, conversion))) {
                assertEquals("$x$", result.get());
            }
        }
    }

    private static Stream<Arguments> tests() {
        return Stream.of(
                Arguments.of("$\\begin{pmatrix}0 & 1 & 0\\\\ 0 & 0 & 1\\\\ 1 & 0 & 0\\end{pmatrix}$",
                        """
                                <math xmlns="http://www.w3.org/1998/Math/MathML">
                                    <matrix>
                                        <matrixrow>
                                            <cn> 0 </cn> <cn> 1 </cn> <cn> 0 </cn>
                                        </matrixrow>
                                        <matrixrow>
                                            <cn> 0 </cn> <cn> 0 </cn> <cn> 1 </cn>
                                        </matrixrow>
                                        <matrixrow>
                                            <cn> 1 </cn> <cn> 0 </cn> <cn> 0 </cn>
                                        </matrixrow>
                                    </matrix>
                                </math>
                                """),
                Arguments.of("${\\eta }_{p}^{2}$",
                        """
                                <mml:math xmlns:mml="http://www.w3.org/1998/Math/MathML">
                                    <mml:mrow>
                                        <mml:msubsup>
                                            <mml:mi>η</mml:mi>
                                            <mml:mi>p</mml:mi>
                                            <mml:mn>2</mml:mn>
                                        </mml:msubsup>
                                    </mml:mrow>
                                </mml:math>
                                """),
                Arguments.of("<Unsupported MathML expression>",
                        """
                                <mml:math xmlns=http://www.w3.org/1998/Math/MathML>
                                    <mml:mrow>
                                        <mml:msubsup>
                                            <mml:mi>η</abc>
                                        </mml:msubsup>
                                    </mml:mrow>
                                </mml:math>
                                """),
                Arguments.of("$\\underset{a}{\\overset{b}{\\int }}\\left(5x+2\\mathrm{sin}\\left(x\\right)\\right)\\mathrm{dx}$",
                        """
                                <math xmlns="http://www.w3.org/1998/Math/MathML">
                                    <munderover>
                                        <mo>&#x222B;</mo>
                                        <mi>a</mi>
                                        <mi>b</mi>
                                    </munderover>
                                    <mfenced separators=''>
                                        <mn>5</mn>
                                        <mi>x</mi>
                                        <mo>+</mo>
                                        <mn>2</mn>
                                        <mi>sin</mi>
                                        <mfenced separators=''>
                                            <mi>x</mi>
                                        </mfenced>
                                    </mfenced>
                                    <mi>dx</mi>
                                </math>
                                """),
                Arguments.of("$\\stackrel{\\to }{v}=\\left({v}_{1},{v}_{2},{v}_{3}\\right)$",
                        """
                                <math xmlns="http://www.w3.org/1998/Math/MathML">
                                    <mover>
                                        <mi>v</mi>
                                        <mo>&#x2192;</mo>
                                    </mover>
                                    <mo>=</mo>
                                    <mfenced>
                                        <msub>
                                            <mi>v</mi>
                                            <mn>1</mn>
                                        </msub>
                                        <msub>
                                            <mi>v</mi>
                                            <mn>2</mn>
                                        </msub>
                                        <msub>
                                            <mi>v</mi>
                                            <mn>3</mn>
                                        </msub>
                                    </mfenced>
                                </math>
                                """)
        );
    }

    @NullMarked
    abstract static class TestTransformerFactory extends TransformerFactory {
    }
}
