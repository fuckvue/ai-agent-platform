package com.kawa.ai.websearch;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 联网搜索：360 搜索为主、必应 RSS 兜底，再抓网页正文。
 *
 * <p>为什么不用必应 RSS 当主力：实测它对中文技术词经常返回不相关结果（甚至返回别的搜索结果页），
 * 360 的 {@code <h3 class="res-title">} + {@code data-mdurl} 结构稳定，且自带真实 URL（不是跳转链接）。
 */
@Slf4j
@Service
public class WebSearchService {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Safari/537.36";

    private static final Pattern RES_LIST = Pattern.compile("(?is)<li[^>]*class=\"res-list\"[^>]*>");
    private static final Pattern H3 = Pattern.compile("(?is)<h3[^>]*>(.*?)</h3>");
    private static final Pattern MDURL = Pattern.compile("(?is)data-mdurl=\"([^\"]+)\"");
    private static final Pattern HREF = Pattern.compile("(?is)<a[^>]*href=\"([^\"]+)\"");
    private static final Pattern DESC = Pattern.compile("(?is)<p[^>]*class=\"res-desc\"[^>]*>(.*?)</p>");
    private static final Pattern TAG = Pattern.compile("<[^>]+>");

    /** 搜索结果条目 */
    @lombok.Data
    @lombok.AllArgsConstructor
    public static class WebResult {
        private String title;
        private String url;
        private String snippet;
    }

    @Value("${trip.ai.web-search.endpoint:https://www.so.com/s}")
    private String endpoint;

    @Value("${trip.ai.web-search.timeout-ms:9000}")
    private int timeoutMs;

    /** 搜索，失败返回空列表（不让 Agent 因为联网失败而崩） */
    public List<WebResult> search(String query, int limit) {
        if (query == null || query.trim().isEmpty()) {
            return new ArrayList<>();
        }
        int want = Math.max(1, Math.min(limit, 10));
        List<WebResult> results = parse360(query.trim(), want);
        if (results.isEmpty()) {
            results = parseBingRss(query.trim(), want);
        }
        log.info("联网搜索「{}」命中 {} 条", query, results.size());
        return results;
    }

    // ------------------------------------------------------------------ 360

    private List<WebResult> parse360(String query, int want) {
        List<WebResult> out = new ArrayList<>();
        try {
            String url = endpoint + "?q=" + URLEncoder.encode(query, "UTF-8");
            String html = new String(httpGet(url, null), StandardCharsets.UTF_8);
            Matcher m = RES_LIST.matcher(html);
            List<Integer> starts = new ArrayList<>();
            while (m.find()) {
                starts.add(m.end());
            }
            Map<String, Boolean> seen = new LinkedHashMap<>();
            for (int i = 0; i < starts.size() && out.size() < want; i++) {
                int from = starts.get(i);
                int to = i + 1 < starts.size() ? starts.get(i + 1) : html.length();
                String block = html.substring(from, Math.min(to, from + 4000));

                Matcher h3 = H3.matcher(block);
                if (!h3.find()) {
                    continue;
                }
                String title = clean(h3.group(1));
                if (title.isEmpty() || title.contains("其他人还搜") || title.contains("相关搜索")) {
                    continue;
                }
                String link = "";
                Matcher md = MDURL.matcher(block);
                if (md.find()) {
                    link = md.group(1).trim();
                } else {
                    Matcher hr = HREF.matcher(h3.group(0));
                    if (hr.find()) {
                        link = hr.group(1).trim();
                    }
                }
                if (link.isEmpty()) {
                    continue;
                }
                if (link.startsWith("/")) {
                    link = "https://www.so.com" + link;
                }
                if (seen.put(link, Boolean.TRUE) != null) {
                    continue;
                }
                Matcher d = DESC.matcher(block);
                String snippet = d.find() ? clean(d.group(1)) : "";
                out.add(new WebResult(title, link, trim(snippet, 300)));
            }
        } catch (Exception e) {
            log.warn("360 搜索失败「{}」: {}", query, e.getMessage());
        }
        return out;
    }

    // ------------------------------------------------------------------ 必应兜底

    private List<WebResult> parseBingRss(String query, int want) {
        List<WebResult> out = new ArrayList<>();
        try {
            String url = "https://cn.bing.com/search?format=rss&q=" + URLEncoder.encode(query, "UTF-8");
            byte[] body = httpGet(url, null);
            String xml = new String(body, StandardCharsets.UTF_8);
            if (xml.startsWith("\uFEFF")) {
                xml = xml.substring(1);
            }
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setFeature("http://xml.org/sax/features/external-general-entities", false);
            f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            DocumentBuilder b = f.newDocumentBuilder();
            org.w3c.dom.Document doc = b.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
            org.w3c.dom.NodeList items = doc.getElementsByTagName("item");
            for (int i = 0; i < items.getLength() && out.size() < want; i++) {
                org.w3c.dom.Element item = (org.w3c.dom.Element) items.item(i);
                String title = nodeText(item, "title");
                String link = nodeText(item, "link");
                if (title.isEmpty() || link.isEmpty()) {
                    continue;
                }
                out.add(new WebResult(title, link, trim(clean(nodeText(item, "description")), 300)));
            }
        } catch (Exception e) {
            log.warn("必应兜底失败「{}」: {}", query, e.getMessage());
        }
        return out;
    }

    // ------------------------------------------------------------------ 抓正文

    public String fetch(String pageUrl) {
        try {
            byte[] body = httpGet(pageUrl, null);
            return trim(clean(new String(body, StandardCharsets.UTF_8)), 6000);
        } catch (Exception e) {
            log.warn("抓取失败 {}: {}", pageUrl, e.getMessage());
            return "";
        }
    }

    // ------------------------------------------------------------------ 内部

    private static String nodeText(org.w3c.dom.Element parent, String tag) {
        org.w3c.dom.NodeList list = parent.getElementsByTagName(tag);
        if (list.getLength() == 0) {
            return "";
        }
        String v = list.item(0).getTextContent();
        return v == null ? "" : clean(v);
    }

    private byte[] httpGet(String url, String referer) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(timeoutMs);
        conn.setReadTimeout(timeoutMs);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("User-Agent", UA);
        conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8");
        conn.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
        if (referer != null) {
            conn.setRequestProperty("Referer", referer);
        }
        conn.setInstanceFollowRedirects(true);
        int code = conn.getResponseCode();
        if (code >= 400) {
            throw new IllegalStateException("HTTP " + code);
        }
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            return bos.toByteArray();
        } finally {
            conn.disconnect();
        }
    }

    /** 去脚本/样式/标签 + 解实体 + 压空白 */
    private static String clean(String html) {
        if (html == null) {
            return "";
        }
        String s = html.replaceAll("(?is)<(script|style|noscript|svg|iframe)[^>]*>.*?</\\1>", " ");
        s = TAG.matcher(s).replaceAll(" ");
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&mdash;", "—").replace("&ldquo;", "“").replace("&rdquo;", "”")
                .replace("&#12290;", "。").replace("&hellip;", "…");
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\n{3,}", "\n\n");
        return s.trim();
    }

    private static String trim(String s, int max) {
        if (s == null) {
            return "";
        }
        return s.length() <= max ? s : s.substring(0, max) + "…";
    }
}
