package jscsssminifier;

import com.google.javascript.jscomp.CompilationLevel;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Command line mode: minifies one file and never opens a window.
 */
final class Cli {

    static final String USAGE = """
            Usage:
              java -jar jscsssminifier.jar --input-path DIR --input-name FILE --output-path DIR [options]

            Required:
              --input-path DIR     Folder that holds the input file
              --input-name FILE    Name of the input file (.js or .css)
              --output-path DIR    Folder to write to (created if missing)

            Options:
              --output-name FILE   Name of the output file (default: the input name)
              --level LEVEL        JavaScript only: whitespace, simple or advanced (default: simple)
              --readable           JavaScript only: keep the output readable
              -h, --help           Show this help

            Exit codes: 0 done, 1 the file could not be minified, 2 wrong arguments.
            """;

    private static final Set<String> VALUES = Set.of("input-path", "input-name", "output-path", "output-name", "level");

    private Cli() {
    }

    static int run(String[] args, PrintStream out, PrintStream err) {
        Map<String, String> opts = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (arg.equals("-h") || arg.equals("--help")) {
                out.print(USAGE);
                return 0;
            }
            if (!arg.startsWith("--")) {
                return usage(err, "Unexpected argument: " + arg);
            }
            String key = arg.substring(2);
            String value = null;
            int eq = key.indexOf('=');
            if (eq >= 0) {
                value = key.substring(eq + 1);
                key = key.substring(0, eq);
            }
            if (key.equals("readable")) {
                opts.put(key, "true");
            } else if (VALUES.contains(key)) {
                if (value == null) {
                    if (i + 1 >= args.length) {
                        return usage(err, "Missing value for --" + key);
                    }
                    value = args[++i];
                }
                opts.put(key, value);
            } else {
                return usage(err, "Unknown option: " + arg);
            }
        }
        for (String required : new String[]{"input-path", "input-name", "output-path"}) {
            if (opts.getOrDefault(required, "").isBlank()) {
                return usage(err, "Missing --" + required);
            }
        }

        String inName = opts.get("input-name");
        String outName = opts.getOrDefault("output-name", inName);
        if (!plainName(inName) || !plainName(outName)) {
            return usage(err, "File names must not contain folders. Use --input-path and --output-path for those.");
        }
        String ext = extension(inName);
        if (!ext.equals(".js") && !ext.equals(".css")) {
            return usage(err, "The input file must be a .js or .css file.");
        }
        if (!extension(outName).equals(ext)) {
            return usage(err, "The output file must also end in " + ext);
        }
        CompilationLevel level;
        try {
            level = level(opts.getOrDefault("level", "simple"));
        } catch (IllegalArgumentException e) {
            return usage(err, "Unknown level: " + opts.get("level") + ". Use whitespace, simple or advanced.");
        }

        Path in;
        Path target;
        try {
            in = Path.of(opts.get("input-path")).resolve(inName);
            target = Path.of(opts.get("output-path")).resolve(outName);
        } catch (InvalidPathException e) {
            return usage(err, "Invalid path: " + e.getMessage());
        }
        if (!Files.isRegularFile(in)) {
            err.println("Input file not found: " + in);
            return 1;
        }
        try {
            long before = Files.size(in);
            long after = Minifier.minify(in, target, level, opts.containsKey("readable"));
            int saved = new Batch.Result(0, true, before, after, "").savedPercent();
            out.println("Saved " + target + " (" + before + " -> " + after + " bytes, " + saved + "% smaller)");
            return 0;
        } catch (MalformedInputException e) {
            err.println("Failed: not a UTF-8 file. Save it as UTF-8 and try again.");
        } catch (IOException | RuntimeException e) {
            err.println("Failed: " + e.getMessage());
        } catch (StackOverflowError | OutOfMemoryError e) {
            err.println("Failed: file too large or too deeply nested for the available memory.");
        }
        return 1;
    }

    /**
     * Accepts the full names or the short forms, in any case.
     */
    static CompilationLevel level(String text) {
        String name = text.trim().toUpperCase(Locale.ROOT);
        name = switch (name) {
            case "WHITESPACE" ->
                "WHITESPACE_ONLY";
            case "SIMPLE" ->
                "SIMPLE_OPTIMIZATIONS";
            case "ADVANCED" ->
                "ADVANCED_OPTIMIZATIONS";
            default ->
                name;
        };
        if (name.equals("BUNDLE")) { // joins files and does not minify
            throw new IllegalArgumentException(text);
        }
        return CompilationLevel.valueOf(name);
    }

    private static boolean plainName(String name) {
        return !name.isBlank() && !name.contains("/") && !name.contains("\\");
    }

    private static String extension(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot).toLowerCase(Locale.ROOT);
    }

    private static int usage(PrintStream err, String problem) {
        err.println(problem);
        err.println();
        err.print(USAGE);
        return 2;
    }
}
