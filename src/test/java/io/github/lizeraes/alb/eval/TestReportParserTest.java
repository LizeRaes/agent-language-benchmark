package io.github.lizeraes.alb.eval;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TestReportParserTest {

    @Test
    void parsesSurefireCountsInAnyAttributeOrder(@TempDir Path workspace) throws IOException {
        var reports = Files.createDirectories(workspace.resolve("target/surefire-reports"));
        Files.writeString(reports.resolve("suite.xml"),
                "<testsuite errors=\"1\" tests=\"6\" skipped=\"1\" failures=\"2\"></testsuite>");
        assertEquals(new TestTotals(2, 3, 1, 6, true), TestReportParser.parseSurefire(workspace));
    }

    @Test
    void parsesUnittestOk() {
        TestTotals totals = TestReportParser.parseUnittest("Ran 3 tests in 0.001s\n\nOK\n");
        assertTrue(totals.parsed());
        assertEquals(3, totals.passed());
        assertEquals(0, totals.failed());
    }

    @Test
    void parsesPytestSummary() {
        TestTotals totals = TestReportParser.parsePytest("=== 2 passed, 1 failed, 1 skipped in 0.1s ===");
        assertTrue(totals.parsed());
        assertEquals(2, totals.passed());
        assertEquals(1, totals.failed());
        assertEquals(1, totals.skipped());
    }

    @Test
    void parsesNodeTap() {
        TestTotals totals = TestReportParser.parseNodeTest("ok 1 deposit\nnot ok 2 transfer\n# tests 2\n# pass 1\n# fail 1\n");
        assertTrue(totals.parsed());
        assertEquals(1, totals.passed());
        assertEquals(1, totals.failed());
    }
}
