package net.vulkanmod.shaderpack;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlslPreprocessorTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void expandsRelativeAndAngleIncludesRecursively() throws Exception {
        Path root = temporaryDirectory.resolve("root.glsl");
        Path local = write("local.glsl", "float local;\n#include \"nested.glsl\"\n");
        Path nested = write("nested.glsl", "float nested;\n");
        Path global = write("global.glsl", "float global;\n");
        List<String> calls = new java.util.ArrayList<>();
        String result = preprocess("#include \"local.glsl\"\n#include <global.glsl>\n", root.toString(),
                (includingPath, include, relative) -> {
                    calls.add(includingPath + "|" + include + "|" + relative);
                    return switch (include) {
                        case "local.glsl" -> local.toString();
                        case "nested.glsl" -> nested.toString();
                        case "global.glsl" -> global.toString();
                        default -> throw new IOException(include);
                    };
                });

        assertTrue(result.contains("float local;"));
        assertTrue(result.contains("float nested;"));
        assertTrue(result.contains("float global;"));
        assertEquals(List.of(root + "|local.glsl|true", local + "|nested.glsl|true",
                root + "|global.glsl|false"), calls);
    }

    @Test
    void reportsIncludeCyclesWithFilesAndIncludeNames() throws Exception {
        Path root = temporaryDirectory.resolve("root.glsl");
        Path first = write("first.glsl", "#include \"second.glsl\"\n");
        Path second = write("second.glsl", "#include \"first.glsl\"\n");
        IOException error = assertThrows(IOException.class, () -> preprocess("#include \"first.glsl\"\n", root.toString(),
                (includingPath, include, relative) -> include.equals("first.glsl") ? first.toString() : second.toString()));

        assertTrue(error.getMessage().contains(second.toString()));
        assertTrue(error.getMessage().contains("first.glsl"));
        assertTrue(error.getMessage().toLowerCase().contains("cycle"));
    }

    @Test
    void reportsMissingIncludesAndResolverFailures() throws Exception {
        Path root = temporaryDirectory.resolve("root.glsl");
        IOException missing = assertThrows(IOException.class, () -> preprocess("#include <absent.glsl>\n", root.toString(),
                (includingPath, include, relative) -> temporaryDirectory.resolve(include).toString()));
        assertTrue(missing.getMessage().contains(root.toString()));
        assertTrue(missing.getMessage().contains("absent.glsl"));

        IOException resolverFailure = assertThrows(IOException.class,
                () -> preprocess("#include \"broken.glsl\"\n", root.toString(), (includingPath, include, relative) -> {
                    throw new IOException("resolver exploded");
                }));
        assertTrue(resolverFailure.getMessage().contains(root.toString()));
        assertTrue(resolverFailure.getMessage().contains("broken.glsl"));
        assertTrue(resolverFailure.getMessage().contains("resolver exploded"));
    }

    @Test
    void evaluatesNestedConditionalBranchesAndIntegerExpressions() throws Exception {
        String source = """
                #define ENABLED 1
                #define LEVEL 2
                #if defined(ENABLED) && !defined(DISABLED) && (LEVEL * 2 + 1 >= 5)
                int selected;
                #if 0
                int hiddenNested;
                #elif 3 % 2 == 1
                int nestedElif;
                #else
                int hiddenElse;
                #endif
                #elif UNKNOWN_IDENTIFIER
                int hiddenElif;
                #else
                int fallback;
                #endif
                #ifndef DISABLED
                int ifndefSelected;
                #endif
                """;
        String result = preprocess(source, "conditional.glsl");

        assertTrue(result.contains("int selected;"));
        assertTrue(result.contains("int nestedElif;"));
        assertTrue(result.contains("int ifndefSelected;"));
        assertFalse(result.contains("hidden"));
        assertFalse(result.contains("fallback"));
    }

    @Test
    void supportsObjectAndFunctionMacrosStringizeAndPaste() throws Exception {
        String source = """
                #define VALUE 3
                #define ADD(a, b) ((a) + (b))
                #define CAT(a, b) a##b
                #define STR(x) #x
                #define ALIAS CAT
                #define SELF SELF
                #define EMPTY
                #define TWICE(x) x+x
                int a = ADD(VALUE, 4);
                int CAT(foo, Bar);
                const char *s = STR(VALUE);
                int ALIAS(x, y);
                int recursive = SELF;
                int empty = EMPTY;
                int twice = TWICE(2);
                """;
        String result = compact(preprocess(source, "macros.glsl"));

        assertTrue(result.contains("inta=((3)+(4));"), result);
        assertTrue(result.contains("intfooBar;"), result);
        assertTrue(result.contains("constchar*s=\"VALUE\";"), result);
        assertTrue(result.contains("intxy;"), result);
        assertTrue(result.contains("intrecursive=SELF;"), result);
        assertTrue(result.contains("intempty=;"), result);
        assertTrue(result.contains("inttwice=2+2;"), result);
    }

    @Test
    void initialDefinesAreReplacementsAndSourceCanOverrideOrUndefThem() throws Exception {
        String source = """
                #define OPTION 9
                #define TEMP 1
                #undef TEMP
                int a = OPTION;
                int b = INITIAL;
                #ifdef TEMP
                int tempStillDefined;
                #endif
                """;
        String result = preprocess(source, "defines.glsl", Map.of("OPTION", "2", "INITIAL", "5", "TEMP", "7"));

        assertTrue(result.contains("int a = 9 ;"), result);
        assertTrue(result.contains("int b = 5 ;"), result);
        assertFalse(result.contains("tempStillDefined"));
    }

    @Test
    void ignoresPseudoDirectivesInCommentsAndStrings() throws Exception {
        String source = """
                #define VALUE 7
                // #define VALUE 9
                /* #if 0
                #endif
                #include "missing.glsl" */
                const char *s = "#include \\"missing.glsl\\" VALUE";
                int x = VALUE; // VALUE
                """;
        String result = preprocess(source, "comments.glsl");

        assertTrue(result.contains("const char *s = \"#include \\\"missing.glsl\\\" VALUE\";"), result);
        assertTrue(result.contains("int x = 7 ;"), result);
        assertFalse(result.contains("#define VALUE 9"));
        assertFalse(result.contains("#endif"));
    }

    @Test
    void hoistsVersionAndExtensionsIncludingThoseFromIncludes() throws Exception {
        Path header = write("header.glsl", "#extension GL_ARB_separate_shader_objects : require\n");
        String source = """
                int body;
                #extension GL_EXT_nonuniform_binding : enable
                #include "header.glsl"
                #version 330 core
                """;
        String result = preprocess(source, temporaryDirectory.resolve("root.glsl").toString(),
                (includingPath, include, relative) -> header.toString());

        assertTrue(result.startsWith("#version 330 core\n#extension GL_EXT_nonuniform_binding : enable\n"
                + "#extension GL_ARB_separate_shader_objects : require\n"), result);
        assertEquals(1, result.split("#version", -1).length - 1);
        assertTrue(result.indexOf("int body;") > result.indexOf("#extension"));
    }

    @Test
    void allowsIncludeGuardCyclesButRejectsUnguardedRecursion() throws Exception {
        Path first = write("guarded-a.glsl", """
                #ifndef GUARDED_A
                #define GUARDED_A
                #include "guarded-b.glsl"
                int fromA;
                #endif
                """);
        Path second = write("guarded-b.glsl", """
                #ifndef GUARDED_B
                #define GUARDED_B
                #include "guarded-a.glsl"
                int fromB;
                #endif
                """);
        String result = preprocess("#include \"guarded-a.glsl\"\n", temporaryDirectory.resolve("root.glsl").toString(),
                (includingPath, include, relative) -> include.equals("guarded-a.glsl") ? first.toString() : second.toString());
        assertTrue(result.contains("int fromA;"), result);
        assertTrue(result.contains("int fromB;"), result);
    }

    @Test
    void parsesOctalIntegerConstants() throws Exception {
        String result = preprocess("#if 010 == 8\nint octal;\n#else\nint decimal;\n#endif\n", "octal.glsl");
        assertTrue(result.contains("int octal;"), result);
        assertFalse(result.contains("int decimal;"), result);
    }

    @Test
    void shortCircuitsLogicalOperators() throws Exception {
        String result = preprocess("""
                #if 1 || (1 / 0)
                int orSelected;
                #endif
                #if 0 && (1 / 0)
                int andHidden;
                #else
                int andElse;
                #endif
                """, "short-circuit.glsl");
        assertTrue(result.contains("int orSelected;"), result);
        assertFalse(result.contains("int andHidden;"), result);
        assertTrue(result.contains("int andElse;"), result);
    }

    @Test
    void rejectsIllegalExpressionsWithFileAndLine() {
        List<String> expressions = List.of("1 +", "defined()", "1 / 0", "1.5", "(1", "1 ? 2 : 3", "1 &&");
        for (String expression : expressions) {
            IOException error = assertThrows(IOException.class,
                    () -> preprocess("#if " + expression + "\nint invalid;\n#endif\n", "bad.glsl"));
            assertTrue(error.getMessage().contains("bad.glsl:1"), expression + ": " + error.getMessage());
        }
    }

    @Test
    void preservesUnsupportedDirectivesAndLineNumbersAcrossContinuations() throws Exception {
        String source = """
                #define SUM \\
                 1 + \\
                 2
                int x = SUM;
                #pragma optimize(on)
                #if SUM == 3
                int selected;
                #endif
                """;
        String result = preprocess(source, "lines.glsl");
        String[] lines = result.split("\n", -1);

        assertTrue(lines[3].contains("int x = 1 + 2 ;"), result);
        assertTrue(lines[4].contains("#pragma optimize(on)"), result);
        assertTrue(lines[6].contains("int selected;"), result);
        assertFalse(result.contains("#define SUM"));
    }

    @Test
    void rejectsMalformedConditionalDirectivesAndUnterminatedComments() {
        assertThrows(IOException.class, () -> preprocess("#else\n", "stray.glsl"));
        assertThrows(IOException.class, () -> preprocess("#if 1\nint x;\n", "unterminated.glsl"));
        assertThrows(IOException.class, () -> preprocess("#if 1\n#else\n#else\n#endif\n", "duplicate.glsl"));
        assertThrows(IOException.class, () -> preprocess("/* never closed\n", "comment.glsl"));
    }

    @Test
    void rejectsMalformedMacroInvocations() {
        assertThrows(IOException.class, () -> preprocess("#define F(x) x\nF(1, 2)\n", "arity.glsl"));
        assertThrows(IOException.class, () -> preprocess("#define F(x) x\nF(1\n", "invocation.glsl"));
        assertThrows(IOException.class, () -> preprocess("#define F(x, x) x\n", "parameters.glsl"));
    }

    @Test
    void inactiveBranchesDoNotResolveIncludesOrEvaluateExpressions() throws Exception {
        String source = """
                #if 0
                #include "missing.glsl"
                #if not valid !
                int hidden;
                #endif
                #define HIDDEN 1
                #elif 1
                int visible;
                #endif
                """;
        String result = preprocess(source, "inactive.glsl");

        assertTrue(result.contains("int visible;"));
        assertFalse(result.contains("hidden"));
        assertFalse(result.contains("missing.glsl"));
    }

    private static String preprocess(String source, String path) throws IOException {
        return GlslPreprocessor.preprocess(source, path, Map.of(), null);
    }

    private static String preprocess(String source, String path, Map<String, String> defines) throws IOException {
        return GlslPreprocessor.preprocess(source, path, defines, null);
    }

    private static String preprocess(String source, String path, GlslPreprocessor.IncludeResolver resolver)
            throws IOException {
        return GlslPreprocessor.preprocess(source, path, Map.of(), resolver);
    }

    private static String compact(String value) {
        return value.replaceAll("\\s+", "");
    }

    private Path write(String name, String content) throws IOException {
        Path file = temporaryDirectory.resolve(name);
        Files.writeString(file, content);
        return file;
    }
}
