package jscsssminifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CliTest {

    @TempDir
    Path dir;

    private int run(String... args) {
        return Cli.run(args, new PrintStream(new ByteArrayOutputStream()), new PrintStream(new ByteArrayOutputStream()));
    }

    @Test
    void minifiesOneFileWithAChosenOutputName() throws IOException {
        Path src = Files.createDirectories(dir.resolve("src"));
        Files.writeString(src.resolve("app_dev.css"), "a { color : red ; }");
        assertEquals(0, run("--input-path", src.toString(), "--input-name", "app_dev.css",
                "--output-path", dir.resolve("out").toString(), "--output-name", "app.min.css"));
        assertEquals("a{color :red}", Files.readString(dir.resolve("out/app.min.css")));
    }

    @Test
    void levelAndEqualsSyntaxWork() throws IOException {
        Files.writeString(dir.resolve("a.js"), "function f(x){ return x; } window.f = f;");
        assertEquals(0, run("--input-path=" + dir, "--input-name=a.js", "--output-path=" + dir.resolve("o"),
                "--level=ADVANCED"));
        assertTrue(Files.exists(dir.resolve("o/a.js")));
    }

    @Test
    void wrongArgumentsReturnTwoAndWriteNothing() {
        assertEquals(2, run("--input-name", "a.js"));
        assertEquals(2, run("--input-path", "x", "--input-name", "a.js", "--output-path", "y", "--level", "bundle"));
        assertEquals(2, run("--input-path", "x", "--input-name", "a.txt", "--output-path", "y"));
        assertEquals(2, run("--input-path", "x", "--input-name", "a.js", "--output-path", "y", "--output-name", "a.css"));
        assertEquals(2, run("--nonsense"));
        assertEquals(0, run("--help"));
    }

    @Test
    void missingFileAndBrokenCodeReturnOne() throws IOException {
        assertEquals(1, run("--input-path", dir.toString(), "--input-name", "none.js", "--output-path", dir.resolve("o").toString()));
        Files.writeString(dir.resolve("bad.js"), "function (");
        assertEquals(1, run("--input-path", dir.toString(), "--input-name", "bad.js", "--output-path", dir.resolve("o").toString()));
        assertFalse(Files.exists(dir.resolve("o/bad.js")));
    }
}
