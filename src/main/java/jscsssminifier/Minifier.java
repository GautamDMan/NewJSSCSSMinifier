package jscsssminifier;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;

import com.google.javascript.jscomp.AbstractCommandLineRunner;
import com.google.javascript.jscomp.CompilationLevel;
import com.google.javascript.jscomp.Compiler;
import com.google.javascript.jscomp.CompilerOptions;
import com.google.javascript.jscomp.SourceFile;

final class Minifier {

    /**
     * Writes only on success, so a failed run never damages earlier output.
     */
    static long minify(Path in, Path out, CompilationLevel level, boolean pretty) throws IOException {
        if (Files.exists(out) && Files.isSameFile(in, out)) {
            throw new IOException("Output would overwrite the source file");
        }
        String code = Files.readString(in);
        String result = in.toString().toLowerCase().endsWith(".css") ? css(code)
                : js(in.getFileName().toString(), code, level, pretty);
        Files.createDirectories(out.getParent());
        Path tmp = out.resolveSibling(out.getFileName() + "." + UUID.randomUUID() + ".tmp");
        try {
            Files.writeString(tmp, result);
            Files.move(tmp, out, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
        return Files.size(out);
    }

    static String js(String name, String code, CompilationLevel level, boolean pretty) throws IOException {
        var options = new CompilerOptions();
        level.setOptionsForCompilationLevel(options);
        options.setLanguageIn(CompilerOptions.LanguageMode.ECMASCRIPT_NEXT);
        options.setLanguageOut(CompilerOptions.LanguageMode.NO_TRANSPILE);
        options.setPrettyPrint(pretty);
        options.setEmitUseStrict(false);
        options.setOutputCharset(StandardCharsets.UTF_8);
        var compiler = new Compiler(new PrintStream(OutputStream.nullOutputStream()));
        var result = compiler.compile(
                AbstractCommandLineRunner.getBuiltinExterns(options.getEnvironment()), List.of(SourceFile.fromCode(name, code)), options);
        if (!result.success) {
            var message = new StringJoiner("\n");
            for (var error : result.errors) {
                message.add(error.toString());
            }
            throw new IOException(message.toString());
        }
        return compiler.toSource();
    }

    /**
     * Conservative: removes only comments, spare whitespace and the last
     * semicolon of a block.
     */
    static String css(String s) throws IOException {
        var out = new StringBuilder(s.length());
        boolean space = false, escaped = false;
        for (int i = 0, n = s.length(); i < n;) {
            char c = s.charAt(i);
            int end = i + 1;
            if (s.startsWith("/*", i)) {
                end = s.indexOf("*/", i + 2) + 2;
                if (end < 2) {
                    throw new IOException("Unclosed comment");
                }
                if (s.startsWith("/*!", i)) {
                    out.append(s, i, end);
                } else {
                    space = true;
                }
            } else if (Character.isWhitespace(c)) {
                space = true;
            } else {
                if (c == '"' || c == '\'') {
                    while (end < n && s.charAt(end) != c) {
                        end += s.charAt(end) == '\\' ? 2 : 1;
                    }
                    if (end >= n) {
                        throw new IOException("Unclosed string");
                    }
                    end++;
                } else if (c == '\\') {
                    end = Math.min(n, i + 2);
                } else if (s.regionMatches(true, i, "url(", 0, 4)) {
                    int j = i + 4;
                    while (j < n && Character.isWhitespace(s.charAt(j))) {
                        j++;
                    }
                    if (j < n && s.charAt(j) != '"' && s.charAt(j) != '\'') {
                        end = s.indexOf(')', j) + 1;
                        if (end == 0) {
                            throw new IOException("Unclosed url(");
                        }
                    }
                }
                int len = out.length();
                char prev = len == 0 ? 0 : out.charAt(len - 1);
                if (space && len > 0 && "{};,".indexOf(c) < 0 && (escaped || "{};,:".indexOf(prev) < 0)) {
                    out.append(' ');
                }
                if (c == '}' && prev == ';' && !escaped) {
                    out.setLength(len - 1);
                }
                out.append(s, i, end);
                space = false;
                escaped = c == '\\';
            }
            i = end;
        }
        return out.toString();
    }
}
