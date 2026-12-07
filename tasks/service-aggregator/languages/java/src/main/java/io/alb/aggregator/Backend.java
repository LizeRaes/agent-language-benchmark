package io.alb.aggregator;

public interface Backend {
    String fetch(String serviceId) throws Exception;
}
