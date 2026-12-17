package io.github.lizeraes.alb.experiment;

import io.github.lizeraes.alb.domain.MetricSource;
import io.github.lizeraes.alb.domain.MetricValue;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

final class SkillUsage {
    static final String OBSERVED = "skill.observed_accesses";
    private static final Pattern READER = Pattern.compile("^(?:cat|sed|head|tail|less|awk|rg|grep|bat)\\s");
    private static final Pattern INTERPRETER = Pattern.compile("^(?:bash|sh|zsh|python3?|node|java)\\s");
    private static final Pattern SHELL_WRAPPER = Pattern.compile("^(?:\\S*/)?(?:bash|zsh|sh)\\s+-[a-z]*c\\s+['\"]");

    private final JsonMapper json;
    private final List<String> folders;
    private final Set<String> reads = new LinkedHashSet<>();
    private final Set<String> scripts = new LinkedHashSet<>();

    SkillUsage(JsonMapper json, String skill) {
        this(json, List.of(skill));
    }

    SkillUsage(JsonMapper json, List<String> skills) {
        this.json = json;
        this.folders = skills.stream().map(skill -> ".agents/skills/" + skill + "/").toList();
    }

    synchronized void observe(String line) {
        try {
            var event = json.readTree(line);
            if (event == null || !"item.completed".equals(event.path("type").asString(""))) return;
            var item = event.path("item");
            String id = item.path("id").asString("");
            if (id.isBlank() || !"command_execution".equals(item.path("type").asString(""))
                    || item.path("exit_code").asInt(-1) != 0 || reads.contains(id) || scripts.contains(id)) return;
            for (String folder : folders) {
                Action action = action(item.path("command").asString(""), folder);
                if (action.read()) reads.add(id);
                if (action.script()) scripts.add(id);
            }
        } catch (RuntimeException malformedEvent) {
            // Non-JSON CLI output is not invocation evidence.
        }
    }

    record Action(boolean read, boolean script) {}

    static Action action(String command, String folder) {
        String unwrapped = SHELL_WRAPPER.matcher(command.strip()).replaceFirst("");
        var directScript = Pattern.compile("^['\"]?\\S*" + Pattern.quote(folder + "scripts/"));
        boolean read = false;
        boolean script = false;
        for (String segment : unwrapped.split("[;&|\\n]+")) {
            String action = segment.stripLeading();
            if (!action.contains(folder)) continue;
            read |= READER.matcher(action).find();
            script |= directScript.matcher(action).find() ||
                    (action.contains(folder + "scripts/") && INTERPRETER.matcher(action).find());
        }
        return new Action(read, script);
    }

    synchronized List<MetricValue> metrics() {
        return List.of(
                new MetricValue(OBSERVED, (double) java.util.stream.Stream.concat(reads.stream(), scripts.stream()).distinct().count(), "actions",
                        MetricSource.DERIVED, "Successful Codex shell actions accessing the selected skill; native loads may be invisible."),
                MetricValue.of("skill.observed_reads", reads.size(), "actions", MetricSource.DERIVED),
                MetricValue.of("skill.observed_script_runs", scripts.size(), "actions", MetricSource.DERIVED)
        );
    }
}
