package eu.frosteby.graphql;

import jakarta.enterprise.context.RequestScoped;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

@RequestScoped
public class OpaDecisionCache {

    private final Map<String, OpaClient.OpaDecision> cache = new ConcurrentHashMap<>();

    public OpaClient.OpaDecision getOrCompute(
            String user,
            String operation,
            String field,
            String targetType,
            Supplier<OpaClient.OpaDecision> supplier
    ) {
        String key = user + "|" + operation + "|" + field + "|" + targetType;
        return cache.computeIfAbsent(key, k -> supplier.get());
    }
}
