package com.kawa.ai.demo;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * 用 Spring AI 的 @Tool 注册工具。
 *
 * <p>对比原来手写的 ToolRegistry + JSON Schema：
 * 这里只写方法和描述，schema 由框架生成，模型看到的工具定义是同一份。
 *
 * <p>注意：工程里真正能上线的是 Java Agent 平台里那套自研工具，
 * 因为它还要带权限、审批、超时、幂等；Spring AI 的 @Tool 只负责「注册给模型看」。
 */
@Component
public class OtaTools {

    private static final Map<String, String> FAULT_CODES = Map.of(
            "E1041", "差分包校验失败｜TBOX｜P1｜建议：清缓存重试 → 比对 md5 → 连续失败改全量包 → 弱网改预约",
            "E2013", "部件握手超时｜MCU｜P2｜建议：检查车端供电与线束，重试升级"
    );

    @Tool(description = "查询 OTA 故障码的等级、所属部件和处理建议")
    public String queryFaultCode(@ToolParam(description = "故障码，例如 E1041") String code) {
        return FAULT_CODES.getOrDefault(code.toUpperCase(), "未收录该故障码：" + code);
    }

    @Tool(description = "查询指定 VIN 车辆的当前版本与升级状态")
    public String queryVehicle(@ToolParam(description = "车架号 VIN") String vin) {
        // 示例数据；真实实现里这里调车云接口
        return "VIN " + vin + "：整车版本 V2.2.0，TBOX 当前 V1.8.3，目标 V2.0.0，状态：待升级";
    }
}
