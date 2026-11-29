package com.kawa.ai.kb;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 整模块导入：给一个教程/仓库入口，自动发现下属页面并全部入库。
 *
 * <p>目前支持两类：
 * <ul>
 *   <li><b>微软 Learn 模块</b>：从页面 meta 里拿 uid → 查官方 API 拿到全部单元地址</li>
 *   <li><b>GitHub 目录</b>：/tree/{ref}/{path} → 官方 contents API 列出目录下所有 .md</li>
 * </ul>
 * 其它链接退化成「只导入这一页」。
 */
@Slf4j
@Component
public class ModuleImporter {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private final WebPageImporter pageImporter;
    private final KnowledgeBaseService kb;
    private final ObjectMapper mapper;
    private final RestTemplate rest;

    public ModuleImporter(WebPageImporter pageImporter, KnowledgeBaseService kb,
                          ObjectMapper mapper, com.kawa.ai.config.AiProperties props) {
        this.pageImporter = pageImporter;
        this.kb = kb;
        this.mapper = mapper;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(6000);
        f.setReadTimeout(20000);
        String proxy = props.getKb() == null ? "" : props.getKb().getHttpProxy();
        if (proxy != null && !proxy.trim().isEmpty()) {
            try {
                String[] parts = proxy.trim().split(":");
                f.setProxy(new java.net.Proxy(java.net.Proxy.Type.HTTP,
                        new java.net.InetSocketAddress(parts[0], Integer.parseInt(parts[1]))));
            } catch (Exception ignored) {
                // 代理配置无效就直连
            }
        }
        this.rest = new RestTemplate(f);
    }

    /** 发现下属页面 → 逐页导入 → 返回汇总 */
    public Map<String, Object> importAll(String url) {
        List<Map<String, String>> pages = discover(url);
        if (pages.isEmpty()) {
            throw new IllegalStateException("这个地址下没有发现可导入的页面（目录里可能只有子目录或没有 .md 文件）");
        }
        List<Map<String, Object>> imported = new ArrayList<>();
        List<Map<String, String>> failed = new ArrayList<>();

        for (Map<String, String> p : pages) {
            String pageUrl = p.get("url");
            try {
                Map<String, Object> page = pageImporter.fetch(pageUrl);
                String title = p.get("title");
                String name = title == null || title.isEmpty() ? (String) page.get("title") : title;
                Map<String, Object> r = kb.importText(name, (String) page.get("markdown"), pageUrl);
                imported.add(r);
            } catch (Exception e) {
                Map<String, String> f = new LinkedHashMap<>();
                f.put("url", pageUrl);
                f.put("error", e.getMessage());
                failed.add(f);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("source", url);
        out.put("discovered", pages.size());
        out.put("imported", imported.size());
        out.put("failed", failed.size());
        out.put("pages", imported);
        out.put("errors", failed);
        return out;
    }

    /** 只发现不导入，方便先确认范围 */
    public List<Map<String, String>> discover(String url) {
        List<Map<String, String>> out = new ArrayList<>();
        String host = hostOf(url);
        if (host.endsWith("learn.microsoft.com")) {
            out.addAll(discoverMsLearn(url));
        } else if (host.endsWith("github.com")) {
            out.addAll(discoverGithub(url));
        }
        if (out.isEmpty()) {
            // GitHub 目录里没有 md 就明确返回空，不要退化成「导入这一个页面」
            if (host.endsWith("github.com") && url.contains("/tree/")) {
                return out;
            }
            Map<String, String> one = new LinkedHashMap<>();
            one.put("title", "");
            one.put("url", url);
            out.add(one);
        }
        return out;
    }

    // ------------------------------------------------------------ 微软 Learn

    private List<Map<String, String>> discoverMsLearn(String url) {
        List<Map<String, String>> out = new ArrayList<>();
        try {
            Matcher m = Pattern.compile("learn\\.microsoft\\.com/([a-z]{2}-[a-z]{2})/training/modules/([^/?#]+)")
                    .matcher(url);
            if (!m.find()) {
                return out;
            }
            String locale = m.group(1);

            // 1) 页面 meta 里拿 uid
            String html = getText(url);
            Matcher um = Pattern.compile("<meta\\s+name=\"uid\"\\s+content=\"([^\"]+)\"").matcher(html);
            if (!um.find()) {
                return out;
            }
            String uid = um.group(1);

            // 2) 官方 API 拿单元列表
            String api = "https://learn.microsoft.com/api/hierarchy/modules/" + uid;
            HttpHeaders h = new HttpHeaders();
            h.set("User-Agent", UA);
            h.set("Accept", "application/json");
            ResponseEntity<String> resp = rest.exchange(api, HttpMethod.GET, new HttpEntity<>(h), String.class);
            JsonNode root = mapper.readTree(resp.getBody());
            for (JsonNode u : root.path("units")) {
                String path = u.path("url").asText("");
                if (path.isEmpty()) {
                    continue;
                }
                Map<String, String> p = new LinkedHashMap<>();
                p.put("title", u.path("title").asText(""));
                p.put("url", "https://learn.microsoft.com/" + locale + path);
                out.add(p);
            }
            log.info("微软模块 {} 发现 {} 个单元", uid, out.size());
        } catch (Exception e) {
            log.warn("微软模块发现失败: {}", e.getMessage());
        }
        return out;
    }

    // ------------------------------------------------------------ GitHub 目录

    private List<Map<String, String>> discoverGithub(String url) {
        List<Map<String, String>> out = new ArrayList<>();
        try {
            Matcher m = Pattern.compile("github\\.com/([^/]+)/([^/]+)/tree/([^/]+)/(.+)").matcher(url);
            if (!m.find()) {
                return out;
            }
            String owner = m.group(1);
            String repo = m.group(2);
            String ref = m.group(3);
            String path = m.group(4);

            String api = "https://api.github.com/repos/" + owner + "/" + repo + "/contents/"
                    + path + "?ref=" + ref;
            HttpHeaders h = new HttpHeaders();
            h.set("User-Agent", UA);
            h.set("Accept", "application/vnd.github+json");
            ResponseEntity<String> resp = rest.exchange(api, HttpMethod.GET, new HttpEntity<>(h), String.class);
            JsonNode arr = mapper.readTree(resp.getBody());
            if (!arr.isArray()) {
                return out;
            }
            for (JsonNode f : arr) {
                String name = f.path("name").asText("");
                String type = f.path("type").asText("");
                String download = f.path("download_url").asText("");
                if (!"file".equals(type) || download.isEmpty()) {
                    continue;
                }
                String lower = name.toLowerCase();
                if (!lower.endsWith(".md") && !lower.endsWith(".markdown")) {
                    continue;
                }
                Map<String, String> p = new LinkedHashMap<>();
                p.put("title", name);
                p.put("url", download);
                out.add(p);
            }
            log.info("GitHub 目录 {}/{} 发现 {} 个 md 文件", owner, repo, out.size());
        } catch (Exception e) {
            log.warn("GitHub 目录发现失败: {}", e.getMessage());
        }
        return out;
    }

    // ------------------------------------------------------------ 工具

    private String getText(String url) {
        HttpHeaders h = new HttpHeaders();
        h.set("User-Agent", UA);
        ResponseEntity<byte[]> resp = rest.exchange(url, HttpMethod.GET, new HttpEntity<>(h), byte[].class);
        byte[] body = resp.getBody();
        if (body == null) {
            return "";
        }
        String ct = resp.getHeaders().getFirst("Content-Type");
        String charset = "UTF-8";
        if (ct != null) {
            Matcher m = Pattern.compile("(?i)charset=([\\w-]+)").matcher(ct);
            if (m.find()) {
                charset = m.group(1);
            }
        }
        try {
            return new String(body, charset);
        } catch (Exception e) {
            return new String(body, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static String hostOf(String url) {
        try {
            String h = java.net.URI.create(url).getHost();
            return h == null ? "" : h;
        } catch (Exception e) {
            return "";
        }
    }
}
