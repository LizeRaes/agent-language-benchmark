package io.github.lizeraes.alb.catalog;

import java.util.List;
import java.util.Map;

public record LanguageTaskSpec(
        String setupCommand,
        String buildCommand,
        String testCommand,
        String performanceCommand,
        List<String> visibleTestGlobs,
        List<HiddenTestCopy> hiddenTests,
        List<String> sourceRoots,
        Map<String, String> env
) {
    public LanguageTaskSpec {
        visibleTestGlobs = visibleTestGlobs == null ? List.of() : List.copyOf(visibleTestGlobs);
        hiddenTests = hiddenTests == null ? List.of() : List.copyOf(hiddenTests);
        sourceRoots = sourceRoots == null ? List.of() : List.copyOf(sourceRoots);
        env = env == null ? Map.of() : Map.copyOf(env);
    }

    public record HiddenTestCopy(String from, String to) {
    }
}
