package io.alb.aggregator;

import java.util.List;

public class ServiceAggregator {
    public ServiceAggregator(Backend backend) {
    }

    public List<GatherResult> gather(List<String> ids, GatherOptions options) {
        throw new UnsupportedOperationException("implement gather");
    }
}
