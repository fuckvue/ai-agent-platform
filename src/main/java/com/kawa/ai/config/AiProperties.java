package com.kawa.ai.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 模块的全部可调参数，统一前缀 trip.ai
 *
 * <p>所有敏感项（api-key、数据库密码）都支持环境变量覆盖，不要写死在代码里：
 * <pre>
 *   DEEPSEEK_API_KEY     大模型 key
 *   TRIP_DB_PASSWORD     数据库密码
 * </pre>
 */
@Data
@ConfigurationProperties(prefix = "trip.ai")
public class AiProperties {

    /** 业务数据源（AI 只读） */
    private Source source = new Source();

    /**
     * 领域：travel（旅游内容）/ ota（车载 OTA 运维）。
     * 决定用哪套知识库语料、哪套工具、哪个系统提示词。
     */
    private String domain = "travel";

    /** 大模型配置 */
    private Llm llm = new Llm();

    /** 图片问答使用的 OpenAI 兼容视觉模型，与文本模型分开配置。 */
    private Vision vision = new Vision();

    /** 可选的 OpenAI 兼容语音转写服务。 */
    private Speech speech = new Speech();

    /** 向量化配置（默认用本地哈希向量，不依赖外网） */
    private Embedding embedding = new Embedding();

    /** RAG 参数 */
    private Rag rag = new Rag();

    /** Agent 参数 */
    private Agent agent = new Agent();

    /** MCP 服务端参数 */
    private Mcp mcp = new Mcp();

    /** 跨域（页面和 AI 服务不同端口时要放开） */
    private Cors cors = new Cors();

    /** 各领域人设：key=域名，value=system prompt；未配置时回落到 llm.system-prompt */
    private Map<String, String> personas = new LinkedHashMap<>();

    /** trip_cloud_52 对接（走网关） */
    private Trip trip = new Trip();

    /** 知识库：URL 抓取相关 */
    private Kb kb = new Kb();

    /** 公网演示保护：访问码 + 每日限额 + 强制只读 */
    private Demo demo = new Demo();

    /** 公众号接入（测试号填 app-id/app-secret 后才能真推客服消息） */
    private Wechat wechat = new Wechat();

    /** 治理层：权限、超时重试、审批、护栏、规划 */
    private Governance governance = new Governance();

    @Data
    public static class Source {
        /** 业务库名，默认就是 trip_article */
        private String schema = "trip_article";

        /** 正文最多入库多少字符，防止单篇游记过大 */
        private int maxContentChars = 20000;
    }

    @Data
    public static class Llm {
        /** 是否启用大模型；false 时 Agent 走规则引擎，功能仍然完整 */
        private boolean enabled = true;
        /** OpenAI 兼容地址，DeepSeek 用 https://api.deepseek.com/v1 */
        private String baseUrl = "https://api.deepseek.com/v1";
        /** key，默认从环境变量 DEEPSEEK_API_KEY 读取 */
        private String apiKey = "";
        /** 模型名 */
        private String model = "deepseek-chat";
        /** 采样温度 */
        private double temperature = 0.3;
        /** 单轮对话里最多允许几次「模型->工具->模型」往返 */
        private int maxToolRounds = 6;
        /** 单轮最多执行的工具调用数（模型可能一次返回很多个） */
        private int maxToolsPerRound = 3;
        /** 单次请求超时（秒） */
        private int timeoutSeconds = 60;
        /** 单次回复最大 token */
        private int maxTokens = 1200;
        /** 系统提示词 */
        private String systemPrompt = defaultSystemPrompt();

        public static String defaultSystemPrompt() {
            return "你是「马蜂窝旅行」平台的智能旅行助手，名字叫小蜂。\n"
                    + "你只能依据工具返回的真实数据回答，不要编造攻略、价格、开放时间。\n"
                    + "工作方式：\n"
                    + "1. 用户问攻略/游记/玩法/目的地时，先调用 search_knowledge 做知识库检索；\n"
                    + "2. 需要精确列表或详情时，调用 list_strategies、get_strategy、list_travels、get_travel、"
                    + "list_destinations；\n"
                    + "3. 问排行、热度、统计时，调用 strategy_rankings、data_stats；\n"
                    + "4. 回答用中文，先给结论，再给 2~5 条要点，最后用「参考」列出引用到的攻略标题。\n"
                    + "如果工具没有检索到内容，直接说明「知识库里没有找到」，不要瞎猜。";
        }
    }

    @Data
    public static class Vision extends Llm {
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "";
        private int maxTokens = 1200;
    }

    @Data
    public static class Embedding {
        /**
         * false：使用内置的字符 n-gram 哈希向量（离线、零依赖、可复现）
         * true ：调用 OpenAI 兼容的 /embeddings 接口（例如本地 Ollama、DashScope）
         */
        private boolean enabled = false;
        private String baseUrl = "https://api.openai.com/v1";
        private String apiKey = "";
        private String model = "text-embedding-3-small";
        /** 本地哈希向量维度 */
        private int dim = 768;
    }

    @Data
    public static class Rag {
        /** 启动时如果索引为空，自动从业务库构建 */
        private boolean autoBuild = true;
        /** 切块大小（字符） */
        private int chunkSize = 400;
        /** 切块重叠（字符） */
        private int chunkOverlap = 80;
        /** 检索返回条数 */
        private int topK = 5;
        /** 低于该分数直接丢弃 */
        private double minScore = 0.02;
        /** 向量分权重，BM25 权重为 1-x */
        private double vectorWeight = 0.65;
    }

    @Data
    public static class Agent {
        /** 一个会话保留多少条历史消息 */
        private int maxHistoryMessages = 12;
        /** 工具结果塞给模型时的最大字符数，避免爆 token */
        private int maxToolResultChars = 4000;
        /** 是否把每一轮对话写进 ai_chat_log */
        private boolean logChat = true;
        /** 会话是否落库（重启不丢、多实例共享） */
        private boolean persistSession = true;
        /** 会话保留天数，0 表示不清理 */
        private int sessionTtlDays = 7;
        /** 会话存储：redis / db */
        private String sessionStore = "redis";
    }

    @Data
    public static class Mcp {
        private String serverName = "trip-travel-mcp";
        private String serverVersion = "1.0.0";
        /** 支持的协议版本，从新到旧 */
        private String defaultProtocolVersion = "2025-03-26";
    }

    @Data
    public static class Kb {
        /** 抓取外网时用的 HTTP 代理，如 127.0.0.1:7897；留空则直连 */
        private String httpProxy = "";
    }

    @Data
    public static class Demo {
        /** 开启后所有 /ai 接口要访问码，按 IP 限次，且强制只读 */
        private boolean enabled = false;
        /** 访问码，发给试用的人 */
        private String accessCode = "";
        /** 每个 IP 每天可调用次数 */
        private int dailyLimitPerIp = 300;
    }

    @Data
    public static class Wechat {
        /** 公众号/测试号 AppID */
        private String appId = "";
        /** AppSecret（只显示一次，从后台复制） */
        private String appSecret = "";
        /** 服务器配置里的 Token，用于签名校验 */
        private String token = "testtoken";
    }

    @Data
    public static class Trip {
        /** trip 网关地址 */
        private String baseUrl = "http://127.0.0.1:9999";
        /** 用于写操作的测试账号 */
        private String username = "15111111111";
        private String password = "1111";
    }

    @Data
    public static class Governance {
        private boolean enabled = true;
        private int toolTimeoutMs = 10000;
        private int maxRetries = 2;
        private long retryBackoffMs = 300;
        private long idempotentTtlSeconds = 300;
        private String defaultRole = "operator";
        private int maxInputChars = 4000;
        private boolean guardInput = true;
        private boolean guardOutput = true;
        private boolean planFirst = true;
        private int planSteps = 3;
    }

    @Data
    public static class Speech {
        private String baseUrl = "";
        private String apiKey = "";
        private String model = "whisper-1";
    }

    @Data
    public static class Cors {
        private String allowedOrigins = "*";
    }
}
