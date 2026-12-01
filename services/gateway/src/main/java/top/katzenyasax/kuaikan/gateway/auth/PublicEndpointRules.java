package top.katzenyasax.kuaikan.gateway.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class PublicEndpointRules {

    private static final Logger log = LoggerFactory.getLogger(PublicEndpointRules.class);

    /** 表示任意方法 */
    private static final String ANY_METHOD = "*";

    private record Rule(String method, Pattern pattern, boolean exact, String raw) {
    }

    private final Map<String, Set<String>> exactByMethod;
    private final List<Rule> regexRules;
    private final List<String> rawList;

    public PublicEndpointRules(GatewayAuthProperties props) {
        Map<String, Set<String>> exactMap = new HashMap<>();
        List<Rule> regexList = new ArrayList<>();
        List<String> allRaw = new ArrayList<>();

        for (String raw : props.getWhitelist()) {
            Rule r = parse(raw, true);
            allRaw.add(r.raw());
            exactMap.computeIfAbsent(r.method(), k -> new HashSet<>()).add(extractExactPath(r.raw()));
        }
        for (String raw : props.getPublicPatterns()) {
            Rule r = parse(raw, false);
            allRaw.add(r.raw());
            String literal = tryLiteralPattern(raw);
            if (literal != null) {
                exactMap.computeIfAbsent(r.method(), k -> new HashSet<>()).add(literal);
            } else {
                regexList.add(r);
            }
        }
        Map<String, Set<String>> frozenExact = new HashMap<>(exactMap.size());
        exactMap.forEach((k, v) -> frozenExact.put(k, Set.copyOf(v)));
        this.exactByMethod = Map.copyOf(frozenExact);
        this.regexRules = List.copyOf(regexList);
        this.rawList = List.copyOf(allRaw);
        log.info("游客放行规则已加载 {} 条（精确 {} 组，正则 {} 条）",
                this.rawList.size(), this.exactByMethod.size(), this.regexRules.size());
        for (String r : this.rawList) {
            log.info("  放行 {}", r);
        }
    }

    private static String extractExactPath(String raw) {
        int space = raw.indexOf(' ');
        return raw.substring(space + 1).trim();
    }

    private static String tryLiteralPattern(String raw) {
        String rest = extractExactPath(raw);
        String body = rest;
        if (body.startsWith("^") && body.endsWith("$")) {
            body = body.substring(1, body.length() - 1);
        }
        if (!body.startsWith("/")) {
            return null;
        }
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (!(Character.isLetterOrDigit(c) || c == '/' || c == '-' || c == '_')) {
                return null;
            }
        }
        return body;
    }

    private static Rule parse(String raw, boolean exact) {
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("游客放行规则不能为空");
        }
        int space = raw.indexOf(' ');
        if (space <= 0) {
            throw new IllegalStateException(
                    "游客放行规则必须以 '<METHOD> ' 开头（任意方法写 *），实际：" + raw);
        }
        String method = raw.substring(0, space).trim().toUpperCase(Locale.ROOT);
        String rest = raw.substring(space + 1).trim();
        if (rest.isEmpty()) {
            throw new IllegalStateException("游客放行规则缺少路径：" + raw);
        }
        return new Rule(method,
                exact ? Pattern.compile(Pattern.quote(rest)) : Pattern.compile(rest),
                exact, raw);
    }

    /** true = 该 (方法, 路径) 对游客开放 */
    public boolean isPublic(String method, String path) {
        String m = method == null ? "" : method.toUpperCase(Locale.ROOT);
        Set<String> methodExact = exactByMethod.get(m);
        if (methodExact != null && methodExact.contains(path)) {
            return true;
        }
        Set<String> anyExact = exactByMethod.get(ANY_METHOD);
        if (anyExact != null && anyExact.contains(path)) {
            return true;
        }
        for (Rule r : regexRules) {
            if (!ANY_METHOD.equals(r.method()) && !r.method().equals(m)) {
                continue;
            }
            if (r.pattern().matcher(path).matches()) {
                return true;
            }
        }
        return false;
    }

    /** 供校验脚本/健康检查读取 */
    public List<String> rawRules() {
        return rawList;
    }
}
