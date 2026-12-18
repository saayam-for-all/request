package org.sfa.request.requesthandler;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** Runs the real workflow file locally, with Java functions in place of the Lambdas. */
@SuppressWarnings("unchecked")
final class WorkflowRunner {

    final Map<String, Object> states;
    final List<String> visited = new ArrayList<>();
    private final String start;
    private final Map<String, Function<Map<String, Object>, Map<String, Object>>> functions;

    WorkflowRunner(Map<String, Function<Map<String, Object>, Map<String, Object>>> functions) throws Exception {
        try (InputStream file = getClass().getResourceAsStream("/stepfunctions/volunteer-matching-v2.asl.json")) {
            Map<String, Object> definition = new ObjectMapper().readValue(file, Map.class);
            states = (Map<String, Object>) definition.get("States");
            start = (String) definition.get("StartAt");
        }
        this.functions = functions;
    }

    /** Returns the name of the state where the workflow ended. */
    String run(String requestId) {
        Map<String, Object> data = new LinkedHashMap<>(Map.of("requestId", requestId));
        String name = start;
        while (true) {
            visited.add(name);
            Map<String, Object> state = (Map<String, Object>) states.get(name);
            switch ((String) state.get("Type")) {
                case "Succeed" -> {
                    return name;
                }
                case "Choice" -> name = choose(state, data);
                case "Task" -> name = callLambda(state, data);
                case "Pass" -> name = (String) state.get("Next");
                case "Fail" -> throw new IllegalStateException((String) state.get("Error"));
                default -> throw new IllegalStateException("Unsupported state " + name);
            }
        }
    }

    private String callLambda(Map<String, Object> state, Map<String, Object> data) {
        Map<String, Object> call = resolve((Map<String, Object>) state.get("Parameters"), data);
        String function = ((String) call.get("FunctionName")).replace("${", "").replace("FunctionArn}", "");
        Map<Map<String, Object>, Integer> retriesUsed = new java.util.IdentityHashMap<>();
        while (true) {
            try {
                Map<String, Object> payload = functions.get(function).apply((Map<String, Object>) call.get("Payload"));
                Map<String, Object> result =
                        resolve((Map<String, Object>) state.get("ResultSelector"), Map.of("Payload", payload));
                data.put(((String) state.get("ResultPath")).substring(2), result);
                return (String) state.get("Next");
            } catch (RuntimeException e) {
                // Like Step Functions: the first Retry rule that matches decides. MaxAttempts
                // defaults to 3. Waiting between attempts is skipped.
                Map<String, Object> retry = firstMatching(
                        (List<Map<String, Object>>) state.getOrDefault("Retry", List.of()), e);
                if (retry != null) {
                    int used = retriesUsed.getOrDefault(retry, 0);
                    if (used < ((Number) retry.getOrDefault("MaxAttempts", 3)).intValue()) {
                        retriesUsed.put(retry, used + 1);
                        continue;
                    }
                }
                Map<String, Object> rule = firstMatching(
                        (List<Map<String, Object>>) state.getOrDefault("Catch", List.of()), e);
                if (rule != null) {
                    return (String) rule.get("Next");
                }
                throw e;
            }
        }
    }

    private static Map<String, Object> firstMatching(List<Map<String, Object>> rules, RuntimeException e) {
        for (Map<String, Object> rule : rules) {
            List<String> errors = (List<String>) rule.get("ErrorEquals");
            if (errors.contains("States.ALL") || errors.contains(e.getClass().getName())) {
                return rule;
            }
        }
        return null;
    }

    private static String choose(Map<String, Object> state, Map<String, Object> data) {
        for (Map<String, Object> rule : (List<Map<String, Object>>) state.get("Choices")) {
            Object value;
            try {
                value = JsonPath.read(data, (String) rule.get("Variable"));
            } catch (PathNotFoundException e) {
                continue;
            }
            if (rule.containsKey("IsPresent")
                    || (rule.containsKey("StringEquals") && rule.get("StringEquals").equals(value))) {
                return (String) rule.get("Next");
            }
        }
        return (String) state.get("Default");
    }

    private static Map<String, Object> resolve(Map<String, Object> template, Map<String, Object> data) {
        Map<String, Object> resolved = new LinkedHashMap<>();
        template.forEach((key, value) -> {
            if (!key.endsWith(".$")) {
                resolved.put(key, value instanceof Map ? resolve((Map<String, Object>) value, data) : value);
            } else {
                resolved.put(key.substring(0, key.length() - 2), JsonPath.read(data, (String) value));
            }
        });
        return resolved;
    }
}
