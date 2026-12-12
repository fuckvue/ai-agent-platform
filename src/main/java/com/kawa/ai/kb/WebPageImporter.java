package com.kawa.ai.kb;

import lombok.extern.slf4j.Slf4j;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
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
 * 网页 / 代码仓库 → Markdown，给「发个链接就入库」用。
 *
 * <p>按站点定制：
 * <ul>
 *   <li>GitHub / Gitee：走 API 或 raw 链接拿 README / 源文件，避免拿到 JS 空壳</li>
 *   <li>微软 / 阿里云 / 谷歌 / GitHub Docs：指定正文选择器，精确取正文</li>
 *   <li>其它站点：启发式（article/main/#content → 文本最多的容器）</li>
 * </ul>
 */
@Slf4j
@Component
public class WebPageImporter {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    /** 站点 → 正文选择器（按顺序尝试） */
    private static final Map<String, String[]> CONTENT_RULES = new LinkedHashMap<>();

    static {
        CONTENT_RULES.put("learn.microsoft.com", new String[]{"div.content", "main#main div.content", "main#main", "article"});
        CONTENT_RULES.put("docs.microsoft.com", new String[]{"div.content", "main#main", "article"});
        CONTENT_RULES.put("help.aliyun.com", new String[]{"div.markdown-body", "article", "div.content"});
        CONTENT_RULES.put("developer.aliyun.com", new String[]{"article", "div.markdown-body"});
        CONTENT_RULES.put("developers.google.com", new String[]{"devsite-content", "article", ".devsite-article-body"});
        CONTENT_RULES.put("docs.github.com", new String[]{"div.markdown-body", "article", "main"});
        CONTENT_RULES.put("kubernetes.io", new String[]{"main", "article", "div.doc-content"});
        CONTENT_RULES.put("spring.io", new String[]{"article", "main", "div.content"});
        CONTENT_RULES.put("developer.mozilla.org", new String[]{"main#content", "article.main-page-content"});
    }

    private static final String REMOVE_SELECTORS = "script,style,noscript,iframe,nav,footer,header,aside,form,"
            + ".nav,.header,.footer,.sidebar,.side-nav,.toc,.breadcrumb,.comment,.comments,.ad,.ads,.advert,"
            + ".feedback,.edit-page,.contributors,.pagination,.related-links,[role=navigation],[aria-hidden=true]";

    private final RestTemplate rest;


    public WebPageImporter(com.kawa.ai.config.AiProperties props) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(6000);
        f.setReadTimeout(20000);
        String proxy = props.getKb() == null ? "" : props.getKb().getHttpProxy();
        if (proxy != null && !proxy.trim().isEmpty()) {
            String[] parts = proxy.trim().split(":");
            try {
                f.setProxy(new java.net.Proxy(java.net.Proxy.Type.HTTP,
                        new java.net.InetSocketAddress(parts[0], Integer.parseInt(parts[1]))));
                log.info("网页抓取走代理 {}", proxy);
            } catch (Exception e) {
                log.warn("代理配置无效 {}: {}", proxy, e.getMessage());
            }
        } else {
            log.info("网页抓取直连（未配置 kb.http-proxy）");
        }
        this.rest = new RestTemplate(f);
    }


    /** 抓取并转 Markdown */
    public Map<String, Object> fetch(String url) {
        if (url == null || !url.startsWith("http")) {
            throw new IllegalArgumentException("url 必须以 http/https 开头");
        }
        String host = hostOf(url);

        // GitHub：仓库根地址 / blob 链接，走 API 或 raw
        if (host.endsWith("github.com")) {
            Map<String, Object> gh = tryGithub(url);
            if (gh != null) {
                return gh;
            }
        }
        // Gitee：同理，走 raw
        if (host.endsWith("gitee.com")) {
            Map<String, Object> ge = tryGitee(url);
            if (ge != null) {
                return ge;
            }
        }

        byte[] bytes;
        String contentType;
        try {
            HttpHeaders h = new HttpHeaders();
            h.set("User-Agent", UA);
            h.set("Accept", "text/html,application/xhtml+xml");
            ResponseEntity<byte[]> resp = rest.exchange(url, HttpMethod.GET, new HttpEntity<>(h), byte[].class);
            bytes = resp.getBody();
            contentType = resp.getHeaders().getFirst("Content-Type");
        } catch (Exception e) {
            throw new IllegalStateException("抓取失败：" + e.getMessage(), e);
        }
        String html = decode(bytes, contentType);
        if (html == null || html.isEmpty()) {
            throw new IllegalStateException("页面内容为空");
        }

        Document doc = Jsoup.parse(html, url);
        String title = firstNonEmpty(
                doc.select("meta[property=og:title]").attr("content"),
                doc.select("h1").first() == null ? "" : doc.select("h1").first().text(),
                doc.title());

        doc.select(REMOVE_SELECTORS).remove();
        Element main = pickByRule(doc, host);
        String md = toMarkdown(main);
        if (md.length() < 60) {
            throw new IllegalStateException("没抓到正文（可能需要 JS 渲染，或站点有反爬）");
        }
        return result(url, title, md);
    }

    // ------------------------------------------------------------ GitHub / Gitee

    /** 支持：仓库根（拿 README）、blob 文件、raw 文件 */
    private Map<String, Object> tryGithub(String url) {
        try {
            Matcher repoMatcher = Pattern.compile("github\\.com/([^/]+)/([^/#?]+)(?:/(?:blob|raw)/([^/]+)/(.+))?")
                    .matcher(url);
            if (!repoMatcher.find()) {
                return null;
            }
            String owner = repoMatcher.group(1);
            String repo = repoMatcher.group(2).replaceAll("\\.git$", "");
            String ref = repoMatcher.group(3);
            String path = repoMatcher.group(4);

            if (path != null) {
                // 文件：转 raw 拿纯文本
                String raw = "https://raw.githubusercontent.com/" + owner + "/" + repo + "/" + ref + "/" + path;
                String text = getText(raw);
                if (text == null) {
                    return null;
                }
                boolean isMd = path.toLowerCase().endsWith(".md") || path.toLowerCase().endsWith(".markdown");
                if (!isMd) {
                    String lang = extOf(path);
                    text = "```" + lang + "\n" + text + "\n```";
                }
                return result(raw, owner + "/" + repo + " · " + path, text);
            }

            // 仓库根：GitHub API 取 README（raw 格式）
            HttpHeaders h = new HttpHeaders();
            h.set("User-Agent", UA);
            h.set("Accept", "application/vnd.github.raw");
            ResponseEntity<String> resp = rest.exchange(
                    "https://api.github.com/repos/" + owner + "/" + repo + "/readme",
                    HttpMethod.GET, new HttpEntity<>(h), String.class);
            String md = resp.getBody();
            if (md == null || md.trim().isEmpty()) {
                return null;
            }
            return result(url, owner + "/" + repo, md);
        } catch (Exception e) {
            log.info("GitHub 直接取失败，回退抓 HTML: {}", e.getMessage());
            return null;
        }
    }

    private Map<String, Object> tryGitee(String url) {
        try {
            Matcher m = Pattern.compile("gitee\\.com/([^/]+)/([^/#?]+)(?:/(?:blob|raw)/([^/]+)/(.+))?")
                    .matcher(url);
            if (!m.find()) {
                return null;
            }
            String owner = m.group(1);
            String repo = m.group(2).replaceAll("\\.git$", "");
            String ref = m.group(3);
            String path = m.group(4);
            if (path != null) {
                String raw = "https://gitee.com/" + owner + "/" + repo + "/raw/" + ref + "/" + path;
                String text = getText(raw);
                if (text != null) {
                    boolean isMd = path.toLowerCase().endsWith(".md");
                    if (!isMd) {
                        text = "```" + extOf(path) + "\n" + text + "\n```";
                    }
                    return result(raw, owner + "/" + repo + " · " + path, text);
                }
            }
            // 仓库根：试 master / main 下的 README（Gitee 有反爬，需要 Referer）
            for (String branch : new String[]{"master", "main"}) {
                for (String name : new String[]{"README.md", "readme.md", "README.MD", "README"}) {
                    String raw = "https://gitee.com/" + owner + "/" + repo + "/raw/" + branch + "/" + name;
                    String text = getTextWithReferer(raw, url);
                    if (text != null && text.length() > 20 && !text.contains("__nox")) {
                        return result(url, owner + "/" + repo, text);
                    }
                }
            }
        } catch (Exception e) {
            log.info("Gitee 直接取失败，回退抓 HTML: {}", e.getMessage());
        }
        return null;
    }

    /** Gitee 等站点要求带 Referer + 浏览器 UA 才给 raw 内容 */
    private String getTextWithReferer(String url, String referer) {
        try {
            HttpHeaders h = new HttpHeaders();
            h.set("User-Agent", UA);
            h.set("Accept", "text/plain,text/markdown,*/*");
            h.set("Referer", referer);
            ResponseEntity<byte[]> resp = rest.exchange(url, HttpMethod.GET, new HttpEntity<>(h), byte[].class);
            return decode(resp.getBody(), resp.getHeaders().getFirst("Content-Type"));
        } catch (Exception e) {
            log.debug("抓取 {} 失败: {}", url, e.getMessage());
            return null;
        }
    }

    private String getText(String url) {
        try {
            HttpHeaders h = new HttpHeaders();
            h.set("User-Agent", UA);
            ResponseEntity<byte[]> resp = rest.exchange(url, HttpMethod.GET, new HttpEntity<>(h), byte[].class);
            String ct = resp.getHeaders().getFirst("Content-Type");
            return decode(resp.getBody(), ct);
        } catch (Exception e) {
            log.debug("抓取 {} 失败: {}", url, e.getMessage());
            return null;
        }
    }

    // ------------------------------------------------------------ 正文提取

    private Element pickByRule(Document doc, String host) {
        for (Map.Entry<String, String[]> e : CONTENT_RULES.entrySet()) {
            if (host.contains(e.getKey())) {
                for (String sel : e.getValue()) {
                    Elements els = doc.select(sel);
                    if (!els.isEmpty()) {
                        Element best = els.first();
                        for (Element el : els) {
                            if (el.text().length() > best.text().length()) {
                                best = el;
                            }
                        }
                        if (best.text().length() > 200) {
                            return best;
                        }
                    }
                }
            }
        }
        return pickMain(doc);
    }

    private Element pickMain(Document doc) {
        String[] selectors = {"article", "main", "#content", "#main", ".article", ".content", ".markdown-body"};
        for (String sel : selectors) {
            Elements els = doc.select(sel);
            if (!els.isEmpty()) {
                Element best = els.first();
                for (Element e : els) {
                    if (e.text().length() > best.text().length()) {
                        best = e;
                    }
                }
                if (best.text().length() > 200) {
                    return best;
                }
            }
        }
        Element body = doc.body();
        if (body == null) {
            return doc;
        }
        Element best = body;
        int bestLen = body.text().length();
        for (Element div : body.select("div,section")) {
            int len = div.text().length();
            if (len > bestLen * 0.6 && div.children().size() < 40) {
                best = div;
                bestLen = len;
            }
        }
        return best;
    }

    // ------------------------------------------------------------ HTML → Markdown

    private String toMarkdown(Element root) {
        StringBuilder sb = new StringBuilder();
        walk(root, sb, 0);
        return sb.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    private void walk(Element el, StringBuilder sb, int depth) {
        if (depth > 30) {
            return;
        }
        for (Element child : el.children()) {
            String tag = child.tagName().toLowerCase();
            switch (tag) {
                case "h1": sb.append("\n# ").append(t(child)).append("\n\n"); break;
                case "h2": sb.append("\n## ").append(t(child)).append("\n\n"); break;
                case "h3": sb.append("\n### ").append(t(child)).append("\n\n"); break;
                case "h4":
                case "h5":
                case "h6": sb.append("\n#### ").append(t(child)).append("\n\n"); break;
                case "p": sb.append(t(child)).append("\n\n"); break;
                case "br": sb.append("\n"); break;
                case "hr": sb.append("\n---\n\n"); break;
                case "ul":
                case "ol": {
                    boolean ordered = "ol".equals(tag);
                    int i = 1;
                    for (Element li : child.children()) {
                        if (!"li".equals(li.tagName())) {
                            continue;
                        }
                        sb.append(ordered ? (i++ + ". ") : "- ").append(t(li)).append('\n');
                    }
                    sb.append('\n');
                    break;
                }
                case "blockquote": sb.append("> ").append(t(child)).append("\n\n"); break;
                case "pre": sb.append("```\n").append(child.text()).append("\n```\n\n"); break;
                case "table": sb.append(table(child)).append("\n\n"); break;
                case "img": {
                    String alt = child.attr("alt");
                    String src = child.attr("abs:src");
                    if (!src.isEmpty()) {
                        sb.append("![").append(alt).append("](").append(src).append(")\n\n");
                    }
                    break;
                }
                default: {
                    if (child.children().isEmpty()) {
                        String text = t(child);
                        if (!text.isEmpty()) {
                            sb.append(text).append('\n');
                        }
                    } else {
                        walk(child, sb, depth + 1);
                    }
                }
            }
        }
    }

    private String t(Element el) {
        String html = el.html();
        html = html.replaceAll("(?is)<br\\s*/?>", "\n");
        html = html.replaceAll("(?is)<strong>(.*?)</strong>", "**$1**");
        html = html.replaceAll("(?is)<b>(.*?)</b>", "**$1**");
        html = html.replaceAll("(?is)<em>(.*?)</em>", "*$1*");
        html = html.replaceAll("(?is)<code>(.*?)</code>", "`$1`");
        html = html.replaceAll("(?is)<a [^>]*href=\"(.*?)\"[^>]*>(.*?)</a>", "[$2]($1)");
        html = html.replaceAll("<[^>]+>", "");
        return Jsoup.parse(html).text().trim();
    }

    private String table(Element table) {
        StringBuilder sb = new StringBuilder();
        boolean head = true;
        for (Element tr : table.select("tr")) {
            List<String> cells = new ArrayList<>();
            for (Element cell : tr.children()) {
                cells.add(cell.text().replace("|", "\\|").trim());
            }
            if (cells.isEmpty()) {
                continue;
            }
            sb.append("| ").append(String.join(" | ", cells)).append(" |\n");
            if (head) {
                sb.append("|");
                for (int i = 0; i < cells.size(); i++) {
                    sb.append(" --- |");
                }
                sb.append('\n');
                head = false;
            }
        }
        return sb.toString();
    }

    // ------------------------------------------------------------ 工具方法

    private static Map<String, Object> result(String url, String title, String md) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("url", url);
        out.put("title", title == null || title.trim().isEmpty() ? url : title.trim());
        out.put("markdown", md);
        out.put("charCount", md.length());
        return out;
    }

    private static String decode(byte[] bytes, String contentType) {
        if (bytes == null) {
            return "";
        }
        String charset = null;
        if (contentType != null) {
            Matcher m = Pattern.compile("(?i)charset=([\\w-]+)").matcher(contentType);
            if (m.find()) {
                charset = m.group(1);
            }
        }
        if (charset == null) {
            String head = new String(bytes, 0, Math.min(bytes.length, 2048),
                    java.nio.charset.StandardCharsets.ISO_8859_1);
            Matcher m2 = Pattern.compile("(?i)<meta[^>]+charset=[\"']?([\\w-]+)").matcher(head);
            if (m2.find()) {
                charset = m2.group(1);
            }
        }
        try {
            return new String(bytes, charset == null || charset.isEmpty() ? "UTF-8" : charset);
        } catch (Exception e) {
            return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private static String hostOf(String url) {
        try {
            return new java.net.URI(url).getHost() == null ? "" : new java.net.URI(url).getHost();
        } catch (Exception e) {
            return "";
        }
    }

    private static String extOf(String path) {
        int i = path.lastIndexOf('.');
        return i > 0 ? path.substring(i + 1).toLowerCase() : "";
    }

    private static String firstNonEmpty(String... vals) {
        for (String v : vals) {
            if (v != null && !v.trim().isEmpty()) {
                return v.trim();
            }
        }
        return "";
    }
}
