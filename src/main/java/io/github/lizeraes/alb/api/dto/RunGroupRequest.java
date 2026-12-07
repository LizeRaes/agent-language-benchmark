package io.github.lizeraes.alb.api.dto;

import java.util.List;

public record RunGroupRequest(String name, String description, List<String> runIds, List<String> batchIds, String comment) {
}
