package com.kawa.init;


import com.alibaba.fastjson2.JSON;
import com.kawa.entity.DestinationEs;
import com.kawa.entity.StrategyEs;
import com.kawa.entity.TravelEs;
import com.kawa.entity.UserInfoEs;
import com.kawa.exception.BusinessException;
import com.kawa.feign.ArticleFeignService;
import com.kawa.feign.UserFeignService;
import com.kawa.qo.QueryObject;
import com.kawa.service.ElasticsearchService;
import com.kawa.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.beanutils.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.context.config.annotation.RefreshScope;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.PostConstruct;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * es数据初始化控制器
 * 查询 mysql 数据 同步到 ES
 */
@Slf4j
@RestController
@RequestMapping("/init")
@RefreshScope       //nacos上 有配置修改 不需要重新启动就可以拉取到最新的配置(为了安全,保护这个接口,不被其他用户访问到)
public class ElasticsearchDataInitController {

    //策略模式

    //用户
    public static final String INIT_USER = "user";   //用户库
    //游记
    public static final String INIT_TRAVEL = "travel";  //文章库
    //攻略
    public static final String INIT_STRATEGY = "strategy"; //文章库
    //目的地
    public static final String INIT_DESTINATION = "destination"; //文章库

    //批量次数常量      
    public static final Integer BATCH_COUNT = 200;

    //数据处理程序策略映射map
    private final Map<String, Function<QueryObject, R<List<Object>>>> DATA_HANDLER_MAP = new HashMap<>();

    //数据处理类 map
    private final Map<String, Class<?>> DATA_CLASS_MAP = new HashMap<>();

    @Autowired
    private ElasticsearchService elasticsearchService;
    @Autowired
    private UserFeignService userFeignService;
    @Autowired
    private ArticleFeignService articleFeignService;


    @Value("${es.init.key}")
    private String initKey;

    /**
     * 程序一运行 且 当前 ElasticsearchDataInitController 初始化完毕 调用该方法
     * PostConstruct是Java自带的注解，在方法上加该注解会在项目启动的时候执行该方法，也可以理解为在spring容器初始化的时候执行该方法。
     */
    //执行顺序 ----------->   1
    @PostConstruct
    public void postConstruct() {

        //使用函数式接口 让方法变成一个参数 达到根据类型 动态调用方法的作用
        // 用户初始化
        DATA_HANDLER_MAP.put(INIT_USER, o -> userFeignService.findList(o.getCurrent(), o.getSize()));
        //map赋值
        //后面进行使用 反射 属性赋值的时候使用
        DATA_CLASS_MAP.put(INIT_USER, UserInfoEs.class);

        // 游记初始化
        DATA_HANDLER_MAP.put(INIT_TRAVEL, queryObject -> articleFeignService.travelSearchList(queryObject));
        //map赋值
        DATA_CLASS_MAP.put(INIT_TRAVEL, TravelEs.class);

        // 攻略初始化
        DATA_HANDLER_MAP.put(INIT_STRATEGY, queryObject -> articleFeignService.strategySearchList(queryObject));
        //map赋值
        DATA_CLASS_MAP.put(INIT_STRATEGY, StrategyEs.class);

        // 目的地初始化
        DATA_HANDLER_MAP.put(INIT_DESTINATION, queryObject -> articleFeignService.destinationSearchList(queryObject));
        //map赋值
        DATA_CLASS_MAP.put(INIT_DESTINATION, DestinationEs.class);

    }

    /**
     * 根据条件 查询 mysql 数据 同步到 ES
     *
     * @param key  nacos上 search的配置文件 es key
     * @param type 同步的类型
     * @return
     */
    //执行顺序 ----------->   2
    @GetMapping("/{key}/{type}")
    public ResponseEntity<?> init(@PathVariable String key, @PathVariable String type) {
        log.info("[ES 数据初始化] -----------------------" + type + "数据初始化开始-----------------------");
        if (StringUtils.isEmpty(key) || !initKey.equals(key)) {
            log.warn("[ES 数据初始化] 非法操作, 请求参数有误 key={}, type={}, initKey={}", key, type, initKey);
            // 如果传入的参数有误, 不是配置文件中配置的路径, 就不允许访问
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }


        // 开始初始化数据
        this.doInit(type);

        log.info("[ES 数据初始化] -----------------------数据初始化结束-----------------------");
        return ResponseEntity.ok().body("init success");
    }

    /**
     * 开始初始化数据
     *
     * @param type
     */
    //执行顺序 ----------->   3
    /** 供门面调用：按类型初始化（不做密钥校验，调用方已在登录拦截器后面） */
    public void initType(String type) {
        this.doInit(type);
    }
    private void doInit(String type) {
        //空容器
        List<Object> dataList = null;
        int current = 1;
        do {
            // 获取并处理远程数据
            dataList = this.handleRemoteDataList(current++, type);
            if (dataList == null || dataList.size() == 0) {
                // 执行完成, 结束循环
                log.info("[ES 数据初始化] 数据初始化完成, 查询不到新的数据... 请求参数为type为{},最后查询的页码为{}", type, current);
                return;
            }

            // 批量保存数据
            log.info("[ES 数据初始化] 数据初始化完成, 封装好了对象,准备添加到es ... 添加的了 {} 条数据 参数为{}", dataList.size(), dataList);
            elasticsearchService.save(dataList);
        } while (true);     //使用死循环可以多次查询 es中的数据  每次循环会对当前页 current进行+1 直到查询不到数据了 说明数据已经全被查询出来 然后跳出循环
    }

    /**
     * 处理远程数据列表
     *
     * @param current
     * @param type
     * @return
     */
    //执行顺序 ----------->   4
    private List<Object> handleRemoteDataList(Integer current, String type) {
        //从map容器中根据类型获取函数式接口
        Function<QueryObject, R<List<Object>>> function = DATA_HANDLER_MAP.get(type);

        if (null == function) {
            throw new BusinessException("初始化参数异常");
        }

        //最核心的代码
        R<List<Object>> result = function.apply(new QueryObject(current, BATCH_COUNT));


        log.info("[ES 数据初始化] 初始化开始, 查询{}数据, 当前查询到第 {} 页 每页 {} 条,data={}", type, current, BATCH_COUNT, JSON.toJSONString(result));

        List<Object> list = result.checkAndGet();

        //判空
        if (list == null || list.size() == 0) {
            return list;
        }

        try {
            List<Object> dataList = new ArrayList<>(list.size());
            //字节码map
            Class<?> clazz = DATA_CLASS_MAP.get(type);

            //使用反射 动态获取属性值 进行 属性赋值操作
            for (Object dto : list) {
                Object esObj = clazz.newInstance();
                //import org.apache.commons.beanutils.BeanUtils;
                BeanUtils.copyProperties(esObj, dto);
                dataList.add(esObj);
            }

            return dataList;
        } catch (Exception e) {
            e.printStackTrace();
        }

        return null;
    }
}
