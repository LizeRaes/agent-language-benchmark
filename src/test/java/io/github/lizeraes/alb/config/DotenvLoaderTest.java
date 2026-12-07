package io.github.lizeraes.alb.config;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DotenvLoaderTest {

    @AfterEach
    void reset() {
        DotenvLoader.resetForTest();
    }

    @Test
    void parsesExportPrefixAndQuotes() {
        String[] exported = DotenvLoader.parseLine("export GEMINI_API_KEY=abc").orElseThrow();
        assertEquals("GEMINI_API_KEY", exported[0]);
        assertEquals("abc", exported[1]);
        assertEquals("secret", DotenvLoader.parseLine("GEMINI_API_KEY=\"secret\"").orElseThrow()[1]);
        assertTrue(DotenvLoader.parseLine("GEMINI_API_KEY=").isEmpty());
        assertTrue(DotenvLoader.parseLine("# GEMINI_API_KEY=nope").isEmpty());
    }

    @Test
    void rereadsFileAfterSaveWithoutRestart(@TempDir Path dir) throws Exception {
        Path env = dir.resolve(".env");
        Files.writeString(env, "ALB_TEST_DOTENV_KEY=\n");
        DotenvLoader.load(env);
        assertNull(DotenvLoader.get("ALB_TEST_DOTENV_KEY"));

        Files.writeString(env, "ALB_TEST_DOTENV_KEY=after-save\n");
        assertEquals("after-save", DotenvLoader.get("ALB_TEST_DOTENV_KEY"));
        int afterFirst = DotenvLoader.generation();

        Files.writeString(env, "ALB_TEST_DOTENV_KEY=second-save\n");
        assertEquals("second-save", DotenvLoader.get("ALB_TEST_DOTENV_KEY"));
        assertTrue(DotenvLoader.generation() > afterFirst);
    }

    @Test
    void fileWinsOverProcessEnvironment(@TempDir Path dir) throws Exception {
        Path env = dir.resolve(".env");
        Files.writeString(env, "PATH=from-file\n");
        DotenvLoader.load(env);
        assertEquals("from-file", DotenvLoader.get("PATH"));
    }
}
