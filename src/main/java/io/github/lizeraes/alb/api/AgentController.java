package io.github.lizeraes.alb.api;

import io.github.lizeraes.alb.agent.AgentAdapter;
import io.github.lizeraes.alb.agent.AgentConfigView;
import io.github.lizeraes.alb.agent.AgentModelDiscovery;
import io.github.lizeraes.alb.agent.AgentRegistry;
import io.github.lizeraes.alb.agent.AgentSettingsStore;
import io.github.lizeraes.alb.agent.AgentStatus;
import io.github.lizeraes.alb.agent.AgentTestResult;
import io.github.lizeraes.alb.agent.AgentUpdateResult;
import io.github.lizeraes.alb.analysis.ModelPriceBook;
import io.github.lizeraes.alb.config.AlbProperties;
import io.github.lizeraes.alb.domain.AgentId;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/agents")
public class AgentController {

    private final AgentRegistry registry;
    private final AlbProperties properties;
    private final AgentSettingsStore settingsStore;
    private final ConcurrentHashMap<String, AgentModelDiscovery> lastModels = new ConcurrentHashMap<>();

    public AgentController(AgentRegistry registry, AlbProperties properties, AgentSettingsStore settingsStore) {
        this.registry = registry;
        this.properties = properties;
        this.settingsStore = settingsStore;
    }

    @GetMapping("/status")
    public List<AgentStatus> status(@RequestParam(required = false) boolean full) {
        return full ? registry.probeAllFull() : registry.probeAll();
    }

    @GetMapping("/{id}/config")
    public AgentConfigView config(@PathVariable String id) {
        AgentAdapter adapter = registry.require(AgentId.fromId(id));
        return view(adapter, lastModels.get(adapter.id().id()));
    }

    @PutMapping("/{id}/settings")
    public AgentConfigView saveSettings(@PathVariable String id, @RequestBody Map<String, String> body) {
        AgentAdapter adapter = registry.require(AgentId.fromId(id));
        settingsStore.put(adapter.id().id(), body);
        return view(adapter, lastModels.get(adapter.id().id()));
    }

    @PostMapping("/{id}/models")
    public AgentConfigView refreshModels(@PathVariable String id) {
        AgentAdapter adapter = registry.require(AgentId.fromId(id));
        AgentModelDiscovery discovery = adapter.discoverModels();
        lastModels.put(adapter.id().id(), discovery);
        return view(adapter, discovery);
    }

    @PostMapping("/{id}/update")
    public AgentUpdateResult update(@PathVariable String id) {
        return registry.require(AgentId.fromId(id)).checkForUpdates();
    }

    @PostMapping("/{id}/test")
    public AgentTestResult test(@PathVariable String id) {
        return registry.smokeTest(AgentId.fromId(id), properties.getPrivateDir());
    }

    private AgentConfigView view(AgentAdapter adapter, AgentModelDiscovery discovery) {
        Map<String, String> merged = new LinkedHashMap<>(adapter.defaultSettings());
        merged.putAll(settingsStore.get(adapter.id().id()));
        AgentModelDiscovery models = discovery;
        if (models == null) {
            models = new AgentModelDiscovery(
                    adapter.suggestedModels(),
                    "",
                    adapter.suggestedModels().isEmpty()
                            ? "Click Refresh models to query the CLI."
                            : "Documented model ids. Click Refresh models to query a live CLI list when the CLI supports it.",
                    ""
            );
        }
        return new AgentConfigView(
                registry.statusOf(adapter),
                adapter.parameters(),
                adapter.defaultSettings(),
                merged,
                models,
                adapter.updateSupported(),
                adapter.updateCommandHint(),
                ModelPriceBook.pricingFor(adapter.id().id())
        );
    }
}
