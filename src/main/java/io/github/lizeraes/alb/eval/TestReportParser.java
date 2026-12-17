package io.github.lizeraes.alb.eval;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

public final class TestReportParser {

    private static final Pattern JUNIT_TESTSUITE = Pattern.compile("<testsuite\\b[^>]*>", Pattern.CASE_INSENSITIVE);
    private static final Pattern JUNIT_COUNT = Pattern.compile("\\s(tests|failures|errors|skipped)=[\"'](\\d+)[\"']");
    private static final Pattern PYTEST = Pattern.compile(
            "(\\d+) passed|(\\d+) failed|(\\d+) skipped|(\\d+) error"
    );
    private static final Pattern UNITTEST = Pattern.compile("Ran (\\d+) tests?.*?$(?:.*?(OK|FAILED \\(.*?\\)))", Pattern.DOTALL | Pattern.MULTILINE);
    private static final Pattern UNITTEST_FAIL = Pattern.compile("FAILED \\(failures=(\\d+)(?:, errors=(\\d+))?(?:, skipped=(\\d+))?\\)");
    private static final Pattern NODE_PASS = Pattern.compile("# pass(?:es)?\\s+(\\d+)|ℹ pass (\\d+)|ok (\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NODE_FAIL = Pattern.compile("# fail(?:ures)?\\s+(\\d+)|ℹ fail (\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NODE_SKIP = Pattern.compile("# skip(?:ped)?\\s+(\\d+)|ℹ skipped (\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern NODE_TESTS = Pattern.compile("# tests\\s+(\\d+)|# (?:ok|not ok).*?tests\\s+(\\d+)", Pattern.CASE_INSENSITIVE);

    private TestReportParser() {
    }

    public static TestTotals parse(Path stdout, Path stderr, Path workspace) {
        TestTotals fromXml = parseSurefire(workspace);
        if (fromXml.parsed()) {
            return fromXml;
        }
        String text = read(stdout) + "\n" + read(stderr);
        TestTotals pytest = parsePytest(text);
        if (pytest.parsed()) {
            return pytest;
        }
        TestTotals unittest = parseUnittest(text);
        if (unittest.parsed()) {
            return unittest;
        }
        TestTotals node = parseNodeTest(text);
        if (node.parsed()) {
            return node;
        }
        return TestTotals.empty();
    }

    static TestTotals parseSurefire(Path workspace) {
        Path reports = workspace.resolve("target").resolve("surefire-reports");
        if (!Files.isDirectory(reports)) {
            return TestTotals.empty();
        }
        int tests = 0;
        int failures = 0;
        int errors = 0;
        int skipped = 0;
        boolean found = false;
        try (Stream<Path> files = Files.list(reports)) {
            for (Path file : files.toList()) {
                if (!file.getFileName().toString().endsWith(".xml")) {
                    continue;
                }
                String xml = Files.readString(file);
                Matcher matcher = JUNIT_TESTSUITE.matcher(xml);
                while (matcher.find()) {
                    Matcher counts = JUNIT_COUNT.matcher(matcher.group());
                    while (counts.find()) {
                        int value = parseInt(counts.group(2));
                        switch (counts.group(1)) {
                            case "tests" -> {
                                found = true;
                                tests += value;
                            }
                            case "failures" -> failures += value;
                            case "errors" -> errors += value;
                            case "skipped" -> skipped += value;
                            default -> throw new IllegalStateException("Unexpected JUnit count");
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            return TestTotals.empty();
        }
        if (!found) {
            return TestTotals.empty();
        }
        int failed = failures + errors;
        int passed = Math.max(0, tests - failed - skipped);
        return new TestTotals(passed, failed, skipped, tests, true);
    }

    static TestTotals parsePytest(String text) {
        Integer passed = null;
        Integer failed = null;
        Integer skipped = null;
        Matcher matcher = PYTEST.matcher(text);
        while (matcher.find()) {
            if (matcher.group(1) != null) {
                passed = Integer.parseInt(matcher.group(1));
            }
            if (matcher.group(2) != null) {
                failed = Integer.parseInt(matcher.group(2));
            }
            if (matcher.group(3) != null) {
                skipped = Integer.parseInt(matcher.group(3));
            }
            if (matcher.group(4) != null) {
                failed = (failed == null ? 0 : failed) + Integer.parseInt(matcher.group(4));
            }
        }
        if (passed == null && failed == null) {
            return TestTotals.empty();
        }
        int p = passed == null ? 0 : passed;
        int f = failed == null ? 0 : failed;
        int s = skipped == null ? 0 : skipped;
        return new TestTotals(p, f, s, p + f + s, true);
    }

    static TestTotals parseUnittest(String text) {
        Matcher ran = Pattern.compile("Ran (\\d+) tests?").matcher(text);
        if (!ran.find()) {
            return TestTotals.empty();
        }
        int total = Integer.parseInt(ran.group(1));
        if (text.contains("\nOK") || text.trim().endsWith("OK")) {
            return new TestTotals(total, 0, 0, total, true);
        }
        Matcher failed = UNITTEST_FAIL.matcher(text);
        if (failed.find()) {
            int failures = parseInt(failed.group(1));
            int errors = parseInt(failed.group(2));
            int skipped = parseInt(failed.group(3));
            int failTotal = failures + errors;
            int passed = Math.max(0, total - failTotal - skipped);
            return new TestTotals(passed, failTotal, skipped, total, true);
        }
        if (text.contains("FAILED")) {
            return new TestTotals(0, total, 0, total, true);
        }
        return TestTotals.empty();
    }

    static TestTotals parseNodeTest(String text) {
        int passed = firstInt(NODE_PASS.matcher(text));
        int failed = firstInt(NODE_FAIL.matcher(text));
        int skipped = firstInt(NODE_SKIP.matcher(text));
        int tests = firstInt(NODE_TESTS.matcher(text));
        Matcher tapOk = Pattern.compile("(?m)^ok \\d+").matcher(text);
        Matcher tapNotOk = Pattern.compile("(?m)^not ok \\d+").matcher(text);
        int tapPassed = 0;
        while (tapOk.find()) {
            tapPassed++;
        }
        int tapFailed = 0;
        while (tapNotOk.find()) {
            tapFailed++;
        }
        if (tapPassed + tapFailed > 0 && passed + failed == 0) {
            passed = tapPassed;
            failed = tapFailed;
            tests = passed + failed + skipped;
        }
        if (passed == 0 && failed == 0 && tests == 0) {
            return TestTotals.empty();
        }
        if (tests == 0) {
            tests = passed + failed + skipped;
        }
        if (passed == 0 && tests > failed + skipped) {
            passed = tests - failed - skipped;
        }
        return new TestTotals(passed, failed, skipped, tests, true);
    }

    private static int firstInt(Matcher matcher) {
        if (matcher.find()) {
            for (int i = 1; i <= matcher.groupCount(); i++) {
                if (matcher.group(i) != null) {
                    return Integer.parseInt(matcher.group(i));
                }
            }
        }
        return 0;
    }

    private static int parseInt(String value) {
        if (value == null || value.isBlank()) {
            return 0;
        }
        return Integer.parseInt(value);
    }

    private static String read(Path path) {
        try {
            if (path != null && Files.isRegularFile(path)) {
                return Files.readString(path);
            }
        } catch (Exception ignored) {
            return "";
        }
        return "";
    }
}
