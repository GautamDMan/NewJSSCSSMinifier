package jscsssminifier;

import static org.junit.jupiter.api.Assertions.*;

import com.google.javascript.jscomp.CompilationLevel;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MinifierTest {
    private static final CompilationLevel SIMPLE = CompilationLevel.SIMPLE_OPTIMIZATIONS;
    @TempDir Path dir;

    @Test void cssKeepsMeaning() throws IOException {
        assertEquals("a :hover{width :calc(1px + 2px)}", Minifier.css("/* x */ a :hover { width : calc(1px + 2px) ; }"));
        assertEquals(".a\\: b{content:\"  /* \"}", Minifier.css(".a\\: b { content: \"  /* \"; }"));
        assertEquals("/*! licence */ a{}", Minifier.css("/*! licence */\na { }"));
        assertThrows(IOException.class, () -> Minifier.css("a{} /* open"));
    }

    @Test void targetStripsSuffixInAnyCase() {
        Path in = dir.resolve("src/app_DEV.js");
        assertEquals(dir.resolve("custom/app.js"), Batch.target(in, "_dev", "custom"));
    }

    @Test void failureKeepsEarlierOutput() throws Exception {
        Path in = Files.writeString(dir.resolve("bad.js"), "function (");
        Path out = Files.writeString(dir.resolve("out.js"), "old");
        var results = new ArrayList<Batch.Result>();
        Batch.run(List.of(in), List.of(out), SIMPLE, false, null, results::add);
        assertFalse(results.getFirst().ok());
        assertEquals("old", Files.readString(out));
    }

    @Test void outputGetsNormalPermissions() throws IOException {
        Path in = Files.writeString(dir.resolve("a.css"), "a { }");
        Path out = dir.resolve("out/a.css");
        Minifier.minify(in, out, SIMPLE, false);
        if (out.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Path normal = Files.createFile(dir.resolve("normal"));
            assertEquals(PosixFilePermissions.toString(Files.getPosixFilePermissions(normal)),
                    PosixFilePermissions.toString(Files.getPosixFilePermissions(out)));
        }
    }
}
