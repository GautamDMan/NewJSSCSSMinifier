package jscsssminifier;

import java.io.IOException;
import java.nio.charset.MalformedInputException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import com.google.javascript.jscomp.CompilationLevel;

/**
 * File processing, with no UI code.
 */
final class Batch {

    record Result(int row, boolean ok, long before, long after, String message) {

        int savedPercent() {
            return before == 0 ? 0 : (int) Math.round(100.0 * (before - after) / before);
        }
    }

    /**
     * A relative folder name is created beside the source's folder.
     */
    static Path target(Path in, String suffix, String folder) {
        String name = in.getFileName().toString();
        int dot = name.lastIndexOf('.');
        String stem = name.substring(0, dot);
        int cut = stem.length() - suffix.length();
        if (!suffix.isEmpty() && cut > 0 && stem.regionMatches(true, cut, suffix, 0, suffix.length())) {
            stem = stem.substring(0, cut);
        }
        Path parent = in.getParent(), base = parent.getParent() != null ? parent.getParent() : parent;
        return base.resolve(folder.trim()).resolve(stem + name.substring(dot)).normalize();
    }

    /**
     * Minifies in parallel. A null note means no log file. Returns the report
     * text.
     */
    static String run(List<Path> inputs, List<Path> outputs, CompilationLevel level, boolean pretty,
            String note, Consumer<Result> listener) throws InterruptedException, ExecutionException {
        var report = new StringBuilder();
        var logs = new HashMap<Path, StringBuilder>();
        int threads = Math.min(4, Runtime.getRuntime().availableProcessors());
        try (var pool = Executors.newFixedThreadPool(threads)) {
            var jobs = new ExecutorCompletionService<Result>(pool);
            for (int i = 0; i < inputs.size(); i++) {
                int row = i;
                jobs.submit(() -> one(row, inputs.get(row), outputs.get(row), level, pretty));
            }
            for (int i = 0; i < inputs.size(); i++) {
                Result r;
                try {
                    r = jobs.take().get();
                } catch (InterruptedException e) {
                    pool.shutdownNow(); // drop files that haven't started
                    throw e;
                }
                String line = inputs.get(r.row()).getFileName() + ": " + r.message() + "\n";
                report.append(line);
                Path logDir = outputs.get(r.row()).getParent().getParent();
                if (logDir != null) {
                    logs.computeIfAbsent(logDir, k -> new StringBuilder()).append(line);
                }
                listener.accept(r);
            }
        }
        if (note != null) {
            for (var entry : logs.entrySet()) {
                try {
                    Files.createDirectories(entry.getKey());
                    Files.writeString(entry.getKey().resolve("log.txt"),
                            "\n" + LocalDateTime.now() + " " + note + "\n" + entry.getValue(),
                            StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                } catch (IOException e) {
                    report.append("Couldn't write log.txt: ").append(e.getMessage()).append('\n');
                }
            }
        }
        return report.toString();
    }

    private static Result one(int row, Path in, Path out, CompilationLevel level, boolean pretty) {
        try {
            long before = Files.size(in);
            long after = Minifier.minify(in, out, level, pretty);
            return new Result(row, true, before, after, "Saved to " + out);
        } catch (MalformedInputException e) {
            return new Result(row, false, 0, 0, "Failed: not a UTF-8 file. Save it as UTF-8 and try again.");
        } catch (IOException | RuntimeException e) {
            return new Result(row, false, 0, 0, "Failed: " + e.getMessage());
        }
    }
}
