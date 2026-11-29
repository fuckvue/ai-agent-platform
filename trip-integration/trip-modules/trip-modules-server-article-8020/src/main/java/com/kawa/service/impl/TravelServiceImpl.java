package com.kawa.service.impl;

import com.alibaba.fastjson2.JSON;
import com.alibaba.fastjson2.JSONObject;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.kawa.dto.UserInfoDTO;
import com.kawa.entity.Travel;
import com.kawa.entity.TravelContent;
import com.kawa.feign.UserInfoFeignService;
import com.kawa.mapper.TravelContentMapper;
import com.kawa.mapper.TravelMapper;
import com.kawa.qo.TravelQuery;
import com.kawa.service.TravelService;
import com.kawa.utils.QiniuUtils;
import com.kawa.utils.R;
import com.kawa.vo.TravelRange;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.UUID;

/**
 *
 */
@Service
@Slf4j
public class TravelServiceImpl extends ServiceImpl<TravelMapper, Travel>
        implements TravelService {

    @Autowired
    private TravelMapper travelMapper;

    @Autowired
    private UserInfoFeignService userInfoFeignService;

    @Autowired
    private TravelContentMapper travelContentMapper;

    @Autowired
    private QiniuUtils qiniuUtils;

    /**
     * 用户端+营运端 分页查询游记文章
     *
     * @param query
     * @return
     */
    @Override
    public Page<Travel> queryPage(TravelQuery query) {

        QueryWrapper<Travel> queryWrapper = new QueryWrapper<>();

        //关键字搜索
        if (query.getKeyword() != null && !query.getKeyword().equals("")) {
            queryWrapper.like("title", query.getKeyword());
        }

        //出发时间
        TravelRange travelTimeRange = query.getTravelTimeRange();
        if (travelTimeRange != null) {
            queryWrapper.between("MONTH(travel_time)", travelTimeRange.getMin(), travelTimeRange.getMax());
        }

        //人均花费
        TravelRange costRange = query.getCostRange();
        if (costRange != null) {
            queryWrapper.between("avg_consume", costRange.getMin(), costRange.getMax());
        }

        //出行天数
        TravelRange dayRange = query.getDayRange();
        if (dayRange != null) {
            queryWrapper.between("day", dayRange.getMin(), dayRange.getMax());
        }

        //排序条件
        String orderByStr = query.getOrderBy();
        if (orderByStr != null && !orderByStr.equals("")) {
            queryWrapper.orderByDesc(orderByStr);
        }

        Page<Travel> page = travelMapper.selectPage(new Page<>(query.getCurrent(), query.getSize()), queryWrapper);

        //拿到分页对象中的 记录 records
        for (Travel record : page.getRecords()) {

            R<UserInfoDTO> userInfoDTO = userInfoFeignService.getById(record.getAuthorId());

            if (userInfoDTO.getCode() != R.CODE_SUCCESS) {
                log.warn("[游记服务] 查询用户作者失败, 返回数据异常: {} ", JSON.toJSONString(userInfoDTO));
            }

            record.setAuthor(userInfoDTO.getData());
        }

        return page;

    }

    /**
     * 用户端-旅游日记-根据id查询旅游日记明细
     *
     * @param id
     * @return
     */
    @Override
    public Travel detail(Long id) {

        //1根据id查询 游记信息
        Travel travel = new Travel();

        if (id == null) {
            return travel;
        }

        travel = super.getById(id);

        //2根据id查询 游记详情信息
        TravelContent travelContent = travelContentMapper.selectById(id);
        travel.setContent(travelContent);

        //3调用 userFeign 接口查询 用户信息
        if (travel.getAuthorId() != null) {
            R<UserInfoDTO> userInfoDTO = userInfoFeignService.getById(travel.getAuthorId());
            UserInfoDTO infoDTO = userInfoDTO.checkAndGet();
            //4封装 游记对象
            travel.setAuthor(infoDTO);
        }

        //5返回
        return travel;
    }

    /**
     * 用户端-旅游日记-上传封面
     *
     * @param pic
     * @return
     */
    @Override
    public Travel saveTravel(Travel travel) {
        if (travel == null) {
            throw new IllegalArgumentException("游记内容不能为空");
        }
        if (travel.getTitle() == null || travel.getTitle().trim().isEmpty()) {
            throw new IllegalArgumentException("游记标题不能为空");
        }
        if (travel.getContent() == null || travel.getContent().getContent() == null
                || travel.getContent().getContent().trim().isEmpty()) {
            throw new IllegalArgumentException("游记正文不能为空");
        }
        java.util.Date now = new java.util.Date();
        if (travel.getCreateTime() == null) {
            travel.setCreateTime(now);
        }
        if (travel.getLastUpdateTime() == null) {
            travel.setLastUpdateTime(now);
        }
        if (travel.getAuthorId() == null) {
            travel.setAuthorId(1L);
        }
        if (travel.getViewnum() == null) {
            travel.setViewnum(0);
        }
        if (travel.getReplynum() == null) {
            travel.setReplynum(0);
        }
        if (travel.getFavornum() == null) {
            travel.setFavornum(0);
        }
        if (travel.getSharenum() == null) {
            travel.setSharenum(0);
        }
        if (travel.getThumbsupnum() == null) {
            travel.setThumbsupnum(0);
        }
        // 直接发布（如需审核可由后台再改状态）
        if (travel.getIspublic() == null) {
            travel.setIspublic(Travel.ISPUBLIC_YES);
        }
        if (travel.getState() == null) {
            travel.setState(Travel.STATE_NORMAL);
        }
        this.save(travel);
        TravelContent content = travel.getContent();
        if (content != null) {
            content.setId(travel.getId());
            travelContentMapper.insert(content);
        }
        return travel;
    }

    public String coverImageUpload(MultipartFile pic) {

        //生成存入的文件名
        //原始文件名
        String originalFilename = pic.getOriginalFilename();

        //拿到后缀名 jpg png
        String extension = StringUtils.getFilenameExtension(originalFilename);

        //生成前缀
        String preName = UUID.randomUUID().toString();

        String fullName = preName + "." + extension;

        try {
            qiniuUtils.upload2Qiniu(pic.getBytes(), fullName);
        } catch (Exception e) {
            throw new IllegalStateException("七牛上传失败: " + e.getMessage(), e);
        }

        return qiniuUtils.urlOf(fullName);
    }

    /**
     * 用户端-旅游日记-上传内容图片
     *
     * @param upfile
     * @return
     */
    @Override
    public JSONObject contentImage(MultipartFile upfile) {

        JSONObject result = new JSONObject();

        //生成存入的文件名
        //原始文件名
        String originalFilename = upfile.getOriginalFilename();

        //拿到后缀名 jpg png
        String extension = StringUtils.getFilenameExtension(originalFilename);

        //生成前缀
        String preName = UUID.randomUUID().toString();

        String fullName = preName + "." + extension;

        try {
            qiniuUtils.upload2Qiniu(upfile.getBytes(), fullName);
        } catch (Exception e) {
            result.put("state", "ERROR");
            result.put("message", "图片上传失败: " + e.getMessage());
            return result;
        }

        //4 返回json对象
        result.put("state", "SUCCESS");
        result.put("url", qiniuUtils.urlOf(fullName));
        return result;
    }

    /**
     * 用户端-游记详情-根据目的地id-查询游记浏览数前3名
     *
     * @param destId
     * @return
     */
    @Override
    public List<Travel> travelsViewnnumTop3(Long destId) {
        //根据 目的id查询 浏览数 前10名攻略信息

        QueryWrapper<Travel> queryWrapper = new QueryWrapper<>();

        queryWrapper.eq("dest_id", destId);

        queryWrapper.orderByDesc("viewnum");

        queryWrapper.last("limit 3");

        List<Travel> travels = travelMapper.selectList(queryWrapper);

        return travels;
    }
}




