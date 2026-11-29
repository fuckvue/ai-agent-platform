package com.kawa.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kawa.entity.Banner;
import com.kawa.qo.QueryObject;
import com.kawa.service.BannerService;
import com.kawa.utils.QiniuUtils;
import com.kawa.utils.R;
import com.kawa.vo.BannerSaveOrEditVo;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/banners")
@Slf4j
public class BannerController {


    @Autowired
    private com.kawa.security.AdminGuard adminGuard;

    @Autowired
    private BannerService bannerService;

    @Autowired
    private QiniuUtils qiniuUtils;


    /**
     * 运营端-广告管理-轮播图管理-分页查询
     */
    @GetMapping("/query")
    public R<Page<Banner>> query(QueryObject qo) {


        QueryWrapper<Banner> queryWrapper = new QueryWrapper<>();

        queryWrapper.like(qo.getKeyword() != null && !qo.getKeyword().equals(""), "title", qo.getKeyword());

        Page<Banner> page = bannerService.page(new Page<>(qo.getCurrent(), qo.getSize()), queryWrapper);

        return R.ok(page);
    }


    /**
     * 运营端-广告管理-轮播图管理-添加轮播图
     */
    @PostMapping("/save")
    public R<Boolean> save(BannerSaveOrEditVo vo) {
        adminGuard.requireAdmin();
        Banner entity = new Banner();
        BeanUtils.copyProperties(vo, entity);
        String fullName = qiniuUtils.md5Save2Qiniu(vo.getCoverUrl());
        entity.setCoverUrl(qiniuUtils.domainName + fullName);
        return R.ok(bannerService.save(entity));
    }


    /**
     * 运营端-广告管理-轮播图详情
     */
    @GetMapping("/detail")
    public R<Banner> query(Long id) {
        Banner banner = bannerService.getById(id);
        return R.ok(banner);
    }


    /**
     * 运营端-广告管理-轮播图管理-编辑轮播图
     */
    @PostMapping("/update")
    public R<Boolean> update(BannerSaveOrEditVo vo) {
        adminGuard.requireAdmin();
        Banner entity = new Banner();
        BeanUtils.copyProperties(vo, entity);
        String fullName = qiniuUtils.md5Save2Qiniu(vo.getCoverUrl());
        entity.setCoverUrl(qiniuUtils.domainName + fullName);
        return R.ok(bannerService.updateById(entity));
    }

    /**
     * 运营端-轮播图管理-删除
     */
    @PostMapping("/delete/{id}")
    public R<Boolean> delete(@PathVariable Long id) {
        adminGuard.requireAdmin();
        return R.ok(bannerService.removeById(id));
    }

    /**
     * 用户端-首页-轮播图-获取游记下的所有上架的轮播图广告
     */
    @GetMapping("/travel")
    public R<List<Banner>> getTravels() {
        LambdaQueryWrapper<Banner> queryWrapper = new LambdaQueryWrapper<Banner>()
                .eq(Banner::getState, 0)
                .eq(Banner::getType, 1);

        List<Banner> banners = bannerService.list(queryWrapper);
        return R.ok(banners);
    }


    /**
     * 用户端-攻略-轮播图-获取攻略下的所有上架的轮播图广告
     */
    @GetMapping("/strategy")
    public R<List<Banner>> getBanners() {
        LambdaQueryWrapper<Banner> queryWrapper = new LambdaQueryWrapper<Banner>()
                .eq(Banner::getState, 0)
                .eq(Banner::getType, 2);

        List<Banner> banners = bannerService.list(queryWrapper);
        return R.ok(banners);
    }


}
