package com.kawa.controller;

import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kawa.dto.TravelDto;
import com.kawa.entity.Travel;
import com.kawa.entity.TravelContent;
import com.kawa.qo.TravelQuery;
import com.kawa.service.TravelContentService;
import com.kawa.service.TravelService;
import com.kawa.utils.R;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/travels")
@Slf4j
public class TravelController {


    @Autowired
    private com.kawa.security.AdminGuard adminGuard;

    @Autowired
    private TravelService travelService;

    @Autowired
    private TravelContentService travelContentService;

    /**
     * 用户端+营运端 分页查询游记文章
     *
     * @param qo
     * @return
     */
    /**
     * 新增游记（AI 助手调用）
     * body: {title, summary, destId, destName, day, avgConsume, coverUrl, content:{content}}
     */
    @PostMapping("/save")
    public R<Travel> save(@RequestBody Travel travel) {
        try {
            Travel saved = travelService.saveTravel(travel);
            return R.ok(saved);
        } catch (IllegalArgumentException e) {
            return R.error(R.CODE_ERROR_PARAM, e.getMessage());
        }
    }

    @GetMapping("/query")
    public R<Map<String, Object>> query(TravelQuery qo,
                                        @RequestParam(required = false) Integer currentPage,
                                        @RequestParam(required = false) Integer pageSize,
                                        @RequestParam(required = false) Integer orderType) {
        // 前端传的是 currentPage / pageSize / orderType，这里显式接一次，
        // 不依赖 QueryObject 上的别名 setter（旧依赖版本会让参数丢失）
        if (currentPage != null && currentPage > 0) {
            qo.setCurrent(currentPage);
        }
        if (pageSize != null && pageSize > 0) {
            qo.setSize(pageSize);
        }
        if (orderType != null) {
            qo.setOrderBy(orderType == 2 ? "create_time" : "viewnum");
        }
        Page<Travel> page = travelService.queryPage(qo);
        // 兼容两套字段名：MyBatis-Plus 用 pages/total，页面模板用 totalPages/totalElements
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("records", page.getRecords());
        data.put("current", page.getCurrent());
        data.put("size", page.getSize());
        data.put("total", page.getTotal());
        data.put("pages", page.getPages());
        data.put("totalPages", page.getPages());
        data.put("totalElements", page.getTotal());
        return R.ok(data);
    }



    /**
     * 运营端-游记管理-审核游记
     */
    @PostMapping("/audit")
    public R<Boolean> list(Long id, int state) {
        adminGuard.requireOperator();
        Travel travel = new Travel();
        travel.setId(id);
        travel.setState(state);
        return R.ok(travelService.updateById(travel));
    }

    /**
     * 运营端-游记管理-批量审核（一键通过 / 一键拒绝）
     *
     * <p>只处理当前处于待审核（state=1）的记录，已发布的不会被误改。
     */
    @PostMapping("/audit/batch")
    public R<Map<String, Object>> batchAudit(@RequestParam String ids, @RequestParam int state) {
        adminGuard.requireOperator();
        if (state != 2 && state != 3) {
            throw new com.kawa.exception.BusinessException(com.kawa.utils.R.CODE_ERROR_PARAM, "只能通过或拒绝");
        }
        List<Long> idList = new java.util.ArrayList<>();
        for (String s : ids.split(",")) {
            if (!s.trim().isEmpty()) { idList.add(Long.valueOf(s.trim())); }
        }
        int ok = 0;
        for (Long id : idList) {
            Travel db = travelService.getById(id);
            // 草稿(0) 和 待审核(1) 都可以批量处理；已发布/已拒绝的跳过
            if (db == null || db.getState() == null || (db.getState() != 0 && db.getState() != 1)) { continue; }
            Travel update = new Travel();
            update.setId(id);
            update.setState(state);
            if (Boolean.TRUE.equals(travelService.updateById(update))) { ok++; }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", idList.size());
        result.put("ok", ok);
        result.put("skipped", idList.size() - ok);
        return R.ok(result);
    }

    /**
     * 运营端-游记管理-待处理数量（草稿 + 待审核，用于按钮上的角标）
     */
    @GetMapping("/audit/pending/count")
    public R<Long> pendingCount() {
        adminGuard.requireOperator();
        return R.ok((long) travelService.count(
                new com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<Travel>().in("state", 0, 1)));
    }


    /**
     * 运营端-游记管理-游记详情
     */
    @GetMapping("/content")
    public R<Travel> list(Long id) {
        //1_查询游记信息
        Travel travel = travelService.getById(id);

        //2_查询游记文本信息
        TravelContent content = travelContentService.getById(id);
        travel.setContent(content);

        return R.ok(travel);
    }

    /**
     * 运营端-游记管理-删除游记
     */
    @PostMapping("/delete/{id}")
    public R<Boolean> delete(@PathVariable Long id) {
        adminGuard.requireOperator();
        //1_删除游记信息
        Boolean result1 = travelService.removeById(id);

        //2_删除游记文本信息
        Boolean result2 = travelContentService.removeById(id);

        return R.ok(result1 & result2);
    }


    /**
     * 用户端-旅游日记-根据id查询旅游日记明细
     */
    @GetMapping("/detail")
    public R<Travel> detail(Long id) {
        Travel travel = travelService.detail(id);
        return R.ok(travel);
    }


    /**
     * 用户端-旅游日记-上传封面
     */
    @PostMapping("/coverImageUpload")
    public R<String> coverImageUpload(MultipartFile pic) {
        String url = null;
        url = travelService.coverImageUpload(pic);
        return R.ok(url);
    }

    /**
     * 用户端-旅游日记-上传内容图片
     */
    @PostMapping("/contentImage")
    public JSONObject contentImage(MultipartFile upfile) {
        JSONObject reslut = new JSONObject();
        reslut = travelService.contentImage(upfile);
        return reslut;

    }


    /**
     * 批量取游记标题（运营端评论列表展示「所属游记」用）
     *
     * @param ids 逗号分隔的游记 id
     */
    @GetMapping("/titles")
    public R<Map<String, Object>> titlesOf(@RequestParam String ids) {
        java.util.List<Long> idList = new java.util.ArrayList<>();
        for (String s : ids.split(",")) {
            String t = s.trim();
            if (t.isEmpty()) {
                continue;
            }
            try {
                idList.add(Long.valueOf(t));
            } catch (NumberFormatException ignore) {
                // 非法 id 跳过
            }
        }
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        if (!idList.isEmpty()) {
            for (Travel t : travelService.listByIds(idList)) {
                map.put(String.valueOf(t.getId()), t.getTitle());
            }
        }
        return R.ok(map);
    }


    /**
     * 查询所有旅游日记
     */
    @GetMapping("/list")
    public R<List<Travel>> list() {
        return R.ok(travelService.list());
    }


    /**
     * feign-根据地名查询游记列表
     *
     * @param keyword
     * @return
     */
    @PostMapping("/findTravelByDestName")
    R<List<TravelDto>> findTravelByDestName(@RequestParam String keyword) {
        QueryWrapper<Travel> queryWrapper = new QueryWrapper<>();

        QueryWrapper<Travel> travelQueryWrapper = queryWrapper.like("dest_name", keyword);

        List<Travel> list = travelService.list(travelQueryWrapper);

        ArrayList<TravelDto> travelDtos = new ArrayList<>();

        for (Travel travel : list) {
            TravelDto travelDto = new TravelDto();
            BeanUtils.copyProperties(travel, travelDto);
            travelDtos.add(travelDto);
        }

        return R.ok(travelDtos);
    }


    /**
     * feign-根据游记id查询攻略游记
     */
    @PostMapping("/getTravelById")
    public R<TravelDto> getTravelById(@RequestParam String id) {
        // 查询游记
        Travel travel = travelService.getById(id);

        TravelDto travelDto = new TravelDto();
        BeanUtils.copyProperties(travel, travelDto);

        return R.ok(travelDto);
    }


}
