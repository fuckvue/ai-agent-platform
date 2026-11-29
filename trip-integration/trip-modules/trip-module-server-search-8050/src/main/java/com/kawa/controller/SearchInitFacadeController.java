package com.kawa.controller;

import com.kawa.init.ElasticsearchDataInitController;

import com.kawa.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 运营端「数据初始化」按钮用的统一入口。
 *
 * <p>原来的 /init/{key}/{type} 需要配置里的密钥，运营端点一次要调 4 个类型；
 * 这里做个门面：一次把游记、攻略、目的地、用户全部同步到 ES。
 */
@Slf4j
@RestController
public class SearchInitFacadeController {

    private static final String[] TYPES = {"travel", "strategy", "destination", "user"};

    @Autowired
    private ElasticsearchDataInitController initController;

    @PostMapping("/dataInit")
    public R<String> dataInit() {
        for (String type : TYPES) {
            try {
                initController.initType(type);
                log.info("[ES 数据初始化] {} 完成", type);
            } catch (Exception e) {
                log.error("[ES 数据初始化] {} 失败: {}", type, e.getMessage());
                return R.error(R.CODE_ERROR_PARAM, type + " 初始化失败: " + e.getMessage());
            }
        }
        return R.ok("初始化完成");
    }
}