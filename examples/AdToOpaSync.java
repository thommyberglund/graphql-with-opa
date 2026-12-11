package com.example.movies.security;

import javax.naming.Context;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.DirContext;
import javax.naming.directory.InitialDirContext;
import javax.naming.directory.SearchControls;
import javax.naming.directory.SearchResult;
import javax.naming.ldap.InitialLdapContext;
import javax.naming.ldap.LdapContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Hashtable;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class AdToOpaSync {

    // SRV record format: "<priority> <weight> <port> <targetHost>."
    private static final Pattern SRV_PATTERN = Pattern.compile("^\\d+\\s+(\\d+)\\s+(\\d+)\\s+(\\S+?)\\.?$");
    private static final Pattern CN_PATTERN = Pattern.compile("(?i)^CN=([^,]+)");

    record SrvTarget(String host, int port, int weight) {}

    public static void main(String[] args) throws Exception {
        String adDomain = System.getenv().getOrDefault("AD_DOMAIN", "corp.example.com");
        String bindDn = System.getenv().getOrDefault("AD_BIND_DN", "CN=svc-opa,OU=ServiceAccounts,DC=corp,DC=example,DC=com");
        String bindPassword = System.getenv().getOrDefault("AD_BIND_PASSWORD", "changeMe");
        String searchBase = System.getenv().getOrDefault("AD_SEARCH_BASE", "DC=corp,DC=example,DC=com");
        String opaDataUrl = System.getenv().getOrDefault("OPA_DATA_URL", "http://localhost:8181/v1/data/ad_directory");

        // 1. Discover Domain Controllers via DNS SRV
        List<SrvTarget> dcs = discoverDomainControllers(adDomain);
        if (dcs.isEmpty()) {
            throw new IllegalStateException("No AD Domain Controllers found via SRV for " + adDomain);
        }

        // 2. Query AD users and group memberships
        Map<String, List<String>> userGroups = fetchUserGroups(dcs, bindDn, bindPassword, searchBase);

        // 3. Serialize JSON and push to OPA Data API
        String jsonPayload = toJson(userGroups);
        pushToOpa(opaDataUrl, jsonPayload);

        System.out.println("Synced " + userGroups.size() + " AD users to " + opaDataUrl);
    }

    public static List<SrvTarget> discoverDomainControllers(String domain) throws NamingException {
        Hashtable<String, String> env = new Hashtable<>();
        env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.dns.DnsContextFactory");
        env.put("java.naming.provider.url", "dns:");

        DirContext ctx = new InitialDirContext(env);
        List<SrvTarget> targets = new ArrayList<>();

        try {
            String srvRecordName = "_ldap._tcp.dc._msdcs." + domain;
            Attributes attrs = ctx.getAttributes(srvRecordName, new String[]{"SRV"});
            Attribute srvAttr = attrs.get("SRV");
            if (srvAttr == null) {
                return List.of();
            }

            for (int i = 0; i < srvAttr.size(); i++) {
                String raw = String.valueOf(srvAttr.get(i)).trim();
                Matcher m = SRV_PATTERN.matcher(raw);
                if (m.matches()) {
                    int weight = Integer.parseInt(m.group(1));
                    int port = Integer.parseInt(m.group(2));
                    String host = m.group(3);
                    targets.add(new SrvTarget(host, port, weight));
                }
            }
        } finally {
            ctx.close();
        }

        // Prefer higher SRV weight first
        targets.sort(Comparator.comparingInt(SrvTarget::weight).reversed());
        return targets;
    }

    public static Map<String, List<String>> fetchUserGroups(
            List<SrvTarget> dcs,
            String bindDn,
            String bindPassword,
            String searchBase
    ) {
        LdapContext ctx = connectWithFailover(dcs, bindDn, bindPassword);
        Map<String, List<String>> users = new TreeMap<>();

        try {
            SearchControls controls = new SearchControls();
            controls.setSearchScope(SearchControls.SUBTREE_SCOPE);
            controls.setReturningAttributes(new String[]{"sAMAccountName", "memberOf"});

            String filter = "(&(objectCategory=person)(objectClass=user)(sAMAccountName=*))";
            NamingEnumeration<SearchResult> results = ctx.search(searchBase, filter, controls);

            while (results.hasMore()) {
                SearchResult entry = results.next();
                Attributes attrs = entry.getAttributes();
                Attribute samAttr = attrs.get("sAMAccountName");
                if (samAttr == null) {
                    continue;
                }

                String username = String.valueOf(samAttr.get());
                List<String> groups = new ArrayList<>();

                Attribute memberOfAttr = attrs.get("memberOf");
                if (memberOfAttr != null) {
                    for (int i = 0; i < memberOfAttr.size(); i++) {
                        String groupDn = String.valueOf(memberOfAttr.get(i));
                        groups.add(extractCommonName(groupDn));
                    }
                }

                users.put(username, groups.stream().distinct().sorted().toList());
            }
        } catch (NamingException e) {
            throw new IllegalStateException("Failed querying Active Directory users", e);
        } finally {
            try {
                ctx.close();
            } catch (NamingException ignored) {
            }
        }

        return users;
    }

    private static LdapContext connectWithFailover(List<SrvTarget> dcs, String bindDn, String bindPassword) {
        for (SrvTarget dc : dcs) {
            // Use ldaps://<host>:636 in production; port 389 shown here if matching SRV port
            String providerUrl = "ldap://" + dc.host() + ":" + dc.port();
            Hashtable<String, String> env = new Hashtable<>();
            env.put(Context.INITIAL_CONTEXT_FACTORY, "com.sun.jndi.ldap.LdapCtxFactory");
            env.put(Context.PROVIDER_URL, providerUrl);
            env.put(Context.SECURITY_AUTHENTICATION, "simple");
            env.put(Context.SECURITY_PRINCIPAL, bindDn);
            env.put(Context.SECURITY_CREDENTIALS, bindPassword);
            env.put("com.sun.jndi.ldap.connect.timeout", "3000");
            env.put("com.sun.jndi.ldap.read.timeout", "5000");

            try {
                return new InitialLdapContext(env, null);
            } catch (NamingException e) {
                System.err.println("DC unreachable (" + providerUrl + "), trying next: " + e.getMessage());
            }
        }
        throw new IllegalStateException("Unable to bind to any discovered Active Directory DC");
    }

    private static String extractCommonName(String distinguishedName) {
        Matcher m = CN_PATTERN.matcher(distinguishedName);
        return m.find() ? m.group(1) : distinguishedName;
    }

    private static String toJson(Map<String, List<String>> userGroups) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("users", userGroups);
        return JsonEncoder.encode(root);
    }

    private static void pushToOpa(String opaDataUrl, String jsonPayload) throws Exception {
        HttpClient client = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

        HttpRequest request = HttpRequest.newBuilder()
            .uri(URI.create(opaDataUrl))
            .header("Content-Type", "application/json")
            .timeout(Duration.ofSeconds(5))
            .PUT(HttpRequest.BodyPublishers.ofString(jsonPayload))
            .build();

        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("OPA push failed with HTTP " + response.statusCode() + ": " + response.body());
        }
    }

    // Minimal zero-dependency JSON encoder for Maps, Lists, Strings, and Booleans
    static final class JsonEncoder {
        static String encode(Object value) {
            if (value == null) {
                return "null";
            }
            if (value instanceof Map<?, ?> map) {
                String entries = map.entrySet().stream()
                    .map(e -> quote(String.valueOf(e.getKey())) + ":" + encode(e.getValue()))
                    .collect(Collectors.joining(","));
                return "{" + entries + "}";
            }
            if (value instanceof Iterable<?> iterable) {
                StringBuilder sb = new StringBuilder("[");
                boolean first = true;
                for (Object item : iterable) {
                    if (!first) sb.append(",");
                    first = false;
                    sb.append(encode(item));
                }
                return sb.append("]").toString();
            }
            if (value instanceof Number || value instanceof Boolean) {
                return value.toString();
            }
            return quote(String.valueOf(value));
        }

        private static String quote(String s) {
            StringBuilder sb = new StringBuilder("\"");
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\b' -> sb.append("\\b");
                    case '\f' -> sb.append("\\f");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> {
                        if (c < 0x20) {
                            sb.append(String.format("\\u%04x", (int) c));
                        } else {
                            sb.append(c);
                        }
                    }
                }
            }
            return sb.append("\"").toString();
        }
    }
}