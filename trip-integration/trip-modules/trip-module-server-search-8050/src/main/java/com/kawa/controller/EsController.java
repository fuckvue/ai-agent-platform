package com.kawa.controller;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.kawa.dto.DestinationDto;
import com.kawa.dto.StrategyDto;
import com.kawa.dto.TravelDto;
import com.kawa.dto.UserInfoDTO;
import com.kawa.entity.DestinationEs;
import com.kawa.entity.StrategyEs;
import com.kawa.entity.TravelEs;
import com.kawa.entity.UserInfoEs;
import com.kawa.feign.ArticleFeignService;
import com.kawa.feign.UserFeignService;
import com.kawa.qo.SearchQueryObject;
import com.kawa.service.ElasticsearchService;
import com.kawa.utils.R;
import com.kawa.vo.SearchResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 首页通用的查询控制器
 */
@RestController
@RequestMapping("/q")
@Slf4j
public class EsController {


    @Autowired
    private ElasticsearchService elasticsearchService;

    @Autowired
    private ArticleFeignService articleFeignService;

    @Autowired
    private UserFeignService userFeignService;


    @GetMapping
    public R<?> search(SearchQueryObject qo) {
        try {
            log.info("[搜索服务] 开始搜索 query={}", JSON.toJSONString(qo));

            // 请求分发器
            switch (qo.getType()) {
                case 0:
                    // 目的地
                    return this.searchForDest(qo);
                case 1:
                    // 攻略
                    return this.searchForStrategy(qo);
                case 2:
                    // 游记
                    return this.searchForTravel(qo);
                case 3:
                    // 用户
                    return this.searchForUserInfo(qo);
                default:
                    // 所有
                    return this.searchForAll(qo);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return R.ok();
    }

    /**
     * 根据关键字查询  攻略 游记 用户 信息 通过es查询  全部的数据
     *
     * @param qo
     * @return
     */
    private R<JSONObject> searchForAll(SearchQueryObject qo) {

        SearchResult result = new SearchResult();

        //查询目的地
        //调用service 的通用查询 方法 并且可以高亮显示
        Page<DestinationDto> destinationDtos = elasticsearchService.searchWithHighlight(
                DestinationEs.class,                                                    //es实体类
                DestinationDto.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> articleFeignService.getDestinationById(id).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "name"); //对哪些字段进行高亮显示

        result.setDests(destinationDtos.getContent());
        result.setTotal(destinationDtos.getTotalElements());

        //查询攻略
        //调用service 的通用查询 方法 并且可以高亮显示
        Page<StrategyDto> strategyDtoPage = elasticsearchService.searchWithHighlight(
                StrategyEs.class,                                                    //es实体类
                StrategyDto.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> articleFeignService.getStrategyById(id).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "title", "subTitle", "summary"); //对哪些字段进行高亮显示


        result.setStrategies(strategyDtoPage.getContent());
        result.setTotal(result.getTotal() + strategyDtoPage.getTotalElements());

        //查询游记
        //调用service 的通用查询 方法 并且可以高亮显示
        Page<TravelDto> travelDtoPage = elasticsearchService.searchWithHighlight(
                TravelEs.class,                                                    //es实体类
                TravelDto.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> articleFeignService.getTravelById(id).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "title", "summary");                                                    //对哪些字段进行高亮显示

        result.setTravels(travelDtoPage.getContent());
        result.setTotal(result.getTotal() + travelDtoPage.getTotalPages());

        //调用service 的通用查询 方法 并且可以高亮显示
        Page<UserInfoDTO> userInfoDTOPage = elasticsearchService.searchWithHighlight(
                UserInfoEs.class,                                                    //es实体类
                UserInfoDTO.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> userFeignService.getUserById(Long.valueOf(id)).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "city", "info");                                                    //对哪些字段进行高亮显示

        result.setUsers(userInfoDTOPage.getContent());
        result.setTotal(result.getTotal() + userInfoDTOPage.getTotalElements());


        JSONObject json = new JSONObject();

        json.put("result", result);
        json.put("qo", qo);

        return R.ok(json);
    }

    /**
     * 根据关键字查询  攻略 游记 用户 信息 没有走es 全部通过mysql查询
     *
     * @param qo
     * @return
     */
    private R<?> searchForDest(SearchQueryObject qo) {

        //搜索统一结果集对象
        SearchResult result = new SearchResult();

        // 1. 远程调用目的地模块根据名称查询目的地
        R<DestinationDto> destResult = articleFeignService.getDestByName(qo.getKeyword());
        DestinationDto dest = destResult.checkAndGet();
        // 2. 判断目的地对象是否存在, 如果不存在, 直接返回空对象
        if (dest != null) {
            result.setTotal(1L);

            // 3. 远程调用攻略接口, 基于目的地名称查询攻略列表
            R<List<StrategyDto>> strategyResult = articleFeignService.findStrategyByDestName(qo.getKeyword());
            List<StrategyDto> strategyDtoList = strategyResult.checkAndGet();
            result.setStrategies(strategyDtoList);
            result.setTotal(result.getTotal() + strategyDtoList.size());

            // 4. 远程调用游记接口, 基于目的地名称查询游记列表
            R<List<TravelDto>> travelResult = articleFeignService.findTravelByDestName(qo.getKeyword());
            List<TravelDto> travelDtoList = travelResult.checkAndGet();
            result.setTravels(travelDtoList);
            result.setTotal(result.getTotal() + travelDtoList.size());

            // 5. 远程调用用户接口, 基于目的地名称查询用户列表
            R<List<UserInfoDTO>> userResult = userFeignService.findUserByDestName(qo.getKeyword());
            List<UserInfoDTO> userInfoDTOList = userResult.checkAndGet();
            result.setUsers(userInfoDTOList);
            result.setTotal(result.getTotal() + userInfoDTOList.size());
        }
        // 6. 封装结果对象并返回
        JSONObject json = new JSONObject();
        json.put("qo", qo);
        json.put("result", result);
        json.put("dest", dest);
        return R.ok(json);
    }

    /**
     * 查询用户籍贯是xx业务逻辑
     *
     * @param qo
     * @return
     */
    private R<JSONObject> searchForUserInfo(SearchQueryObject qo) {
        //调用service 的通用查询 方法 并且可以高亮显示
        Page<UserInfoDTO> page = elasticsearchService.searchWithHighlight(
                UserInfoEs.class,                                                    //es实体类
                UserInfoDTO.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> userFeignService.getUserById(Long.valueOf(id)).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "city", "info");                                                    //对哪些字段进行高亮显示

        JSONObject json = new JSONObject();
        json.put("page", page);
        json.put("qo", qo);
        return R.ok(json);
    }

    /**
     * 查询游记的业务逻辑
     *
     * @param qo
     * @return
     */
    private R<JSONObject> searchForTravel(SearchQueryObject qo) {
        //调用service 的通用查询 方法 并且可以高亮显示
        Page<TravelDto> page = elasticsearchService.searchWithHighlight(
                TravelEs.class,                                                    //es实体类
                TravelDto.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> articleFeignService.getTravelById(id).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "title", "summary");                                                    //对哪些字段进行高亮显示

        JSONObject json = new JSONObject();
        json.put("page", page);
        json.put("qo", qo);
        return R.ok(json);
    }

    /**
     * 查询攻略的业务逻辑
     *
     * @param qo
     * @return
     */
    private R<JSONObject> searchForStrategy(SearchQueryObject qo) {

        //调用service 的通用查询 方法 并且可以高亮显示
        Page<StrategyDto> page = elasticsearchService.searchWithHighlight(
                StrategyEs.class,                                                    //es实体类
                StrategyDto.class,                                                   //最终希望返回的对象
                qo,                                                                  //查询封装对象
                (clazz, id) -> articleFeignService.getStrategyById(id).checkAndGet(),//转换器业务(以前手动写set方法进行转换)函数式接口 方法的参数本身也是一个方法
                "title", "subTitle", "summary"); //对哪些字段进行高亮显示

        JSONObject json = new JSONObject();
        json.put("page", page);
        json.put("qo", qo);
        return R.ok(json);

    }


}
