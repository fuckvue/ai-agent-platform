package com.kawa.controller;


import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.kawa.components.AuthenticationUtils;
import com.kawa.exception.BusinessException;
import com.kawa.utils.Md5Utils;
import com.kawa.anno.RequireLogin;
import com.kawa.dto.UserInfoDTO;
import com.kawa.entity.UserInfo;
import com.kawa.key.StrategyRedisKeyPrefix;
import com.kawa.key.UserRedisKeyPrefix;
import com.kawa.service.UserFavorStrategiesService;
import com.kawa.service.UserInfoService;
import com.kawa.utils.R;
import com.kawa.utils.RedisCache;
import com.kawa.vo.LoginUserVo;
import com.kawa.vo.RegisterRequest;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/user")
public class UserController {


    @Autowired
    private UserInfoService userInfoService;

    @Autowired
    private UserFavorStrategiesService userFavorStrategiesService;

    @Autowired
    private RedisCache redisCache;

    @Autowired
    private AuthenticationUtils authenticationUtils;

    /**
     * 手机号是否注册
     */
    @GetMapping("/phone/exists")
    public R<Boolean> checkPhoneExists(String phone) {
        //根据手机号 查询 user_info 是否存在该条数据
        QueryWrapper<UserInfo> queryWrapper = new QueryWrapper<>();
        queryWrapper.eq("phone", phone);
        UserInfo userInfo = userInfoService.getOne(queryWrapper);
        return R.ok(userInfo != null);
    }


        // ------------------------------------------------------------------ 个人中心

    /** 当前登录用户（个人设置页用） */
    @GetMapping("/profile")
    public R<UserInfo> profile() {
        UserInfo me = authenticationUtils.getUser();
        if (me == null) {
            throw new BusinessException(505, "用户未认证");
        }
        // 登录态缓存的用户可能缺字段（如 level），按 id 重新取一次库
        UserInfo db = userInfoService.getById(me.getId());
        UserInfo src = db != null ? db : me;
        UserInfo safe = new UserInfo();
        safe.setId(src.getId());
        safe.setNickname(src.getNickname());
        safe.setPhone(src.getPhone());
        safe.setLevel(src.getLevel() == null ? 0 : src.getLevel());
        safe.setCity(src.getCity());
        safe.setHeadImgUrl(src.getHeadImgUrl());
        safe.setGender(src.getGender() == null ? 0 : src.getGender());
        safe.setState(src.getState());
        return R.ok(safe);
    }

    /** 修改自己的昵称 / 头像 */
    @PostMapping("/profile/update")
    public R<Boolean> updateProfile(@RequestParam(required = false) String nickname,
                                    @RequestParam(required = false) String headImgUrl) {
        UserInfo me = authenticationUtils.getUser();
        if (me == null) {
            throw new BusinessException(505, "用户未认证");
        }
        // 注意：UserInfo 的 level/gender/state 有默认初始值（0），
        // 直接用 new UserInfo() 更新会把库里这些字段清零，所以先取原行再改。
        UserInfo db = userInfoService.getById(me.getId());
        if (db == null) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "用户不存在");
        }
        if (nickname != null && !nickname.trim().isEmpty()) {
            db.setNickname(nickname.trim());
        }
        if (headImgUrl != null && !headImgUrl.trim().isEmpty()) {
            db.setHeadImgUrl(headImgUrl.trim());
        }
        return R.ok(userInfoService.updateById(db));
    }

    /** 修改自己的密码：校验旧密码 */
    @PostMapping("/password/change")
    public R<Boolean> changePassword(@RequestParam String oldPassword,
                                     @RequestParam String newPassword) {
        UserInfo me = authenticationUtils.getUser();
        if (me == null) {
            throw new BusinessException(505, "用户未认证");
        }
        if (oldPassword == null || newPassword == null || newPassword.length() < 4) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "新密码至少 4 位");
        }
        UserInfo db = userInfoService.getById(me.getId());
        String realPassword = db != null && db.getPassword() != null ? db.getPassword() : me.getPassword();
        String oldHash = Md5Utils.getMD5(oldPassword + me.getPhone());
        if (realPassword == null || !oldHash.equalsIgnoreCase(realPassword)) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "原密码不正确");
        }
        UserInfo update = userInfoService.getById(me.getId());
        if (update == null) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "用户不存在");
        }
        update.setPassword(Md5Utils.getMD5(newPassword + me.getPhone()));
        userInfoService.updateById(update);

        // 密码改了就让旧会话失效，强制重新登录
        try {
            redisCache.deleteObject(UserRedisKeyPrefix.USER_LOGIN_INFO_STRING.fullKey(me.getPhone()));
        } catch (Exception e) {
            System.err.println("清除登录态失败: " + e.getMessage());
        }
        return R.ok(true);
    }

    // ------------------------------------------------------------------ 管理端：用户维护

    private UserInfo requireAdmin() {
        UserInfo op = authenticationUtils.getUser();
        if (op == null) {
            throw new BusinessException(505, "用户未认证");
        }
        if (op.getLevel() == null || op.getLevel() < 1000) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "只有管理员可以维护用户");
        }
        return op;
    }

    /** 管理员创建用户（不走短信验证码） */
    @PostMapping("/admin/create")
    public R<UserInfo> adminCreate(@RequestParam String phone,
                                   @RequestParam String nickname,
                                   @RequestParam(defaultValue = "1111") String password,
                                   @RequestParam(defaultValue = "11") Integer level,
                                   @RequestParam(defaultValue = "深圳") String city) {
        requireAdmin();
        if (phone == null || phone.trim().isEmpty()) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "手机号不能为空");
        }
        QueryWrapper<UserInfo> q = new QueryWrapper<>();
        q.eq("phone", phone.trim()).last("limit 1");
        if (userInfoService.getOne(q) != null) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "该手机号已存在");
        }
        UserInfo u = new UserInfo();
        u.setPhone(phone.trim());
        u.setNickname(nickname == null || nickname.trim().isEmpty() ? phone.trim() : nickname.trim());
        u.setPassword(Md5Utils.getMD5(password + phone.trim()));
        u.setLevel(level);
        u.setCity(city);
        u.setState(0);
        u.setGender(1);
        u.setHeadImgUrl("/images/default.jpg");
        userInfoService.save(u);
        return R.ok(u);
    }

    /** 管理员删除用户 */
    @PostMapping("/admin/delete/{id}")
    public R<Boolean> adminDelete(@PathVariable Long id) {
        UserInfo op = requireAdmin();
        if (id == null || id.equals(op.getId())) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "不能删除自己");
        }
        UserInfo target = userInfoService.getById(id);
        if (target == null) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "用户不存在");
        }
        if (target.getLevel() != null && target.getLevel() >= 1000) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "不能删除管理员账号");
        }
        return R.ok(userInfoService.removeById(id));
    }

    /** 管理员查看用户列表 */
    @PostMapping("/admin/list")
    public R<List<UserInfo>> adminList(@RequestParam(defaultValue = "1") Integer current,
                                       @RequestParam(defaultValue = "20") Integer size) {
        requireAdmin();
        Page<UserInfo> page = userInfoService.page(new Page<>(current, size),
                new QueryWrapper<UserInfo>().orderByAsc("id"));
        return R.ok(page.getRecords());
    }
/**
     * 注册用户
     */
    @PostMapping("/register")
    @RequireLogin
    public R<Boolean> register(RegisterRequest registerRequest) {
        return R.ok(userInfoService.register(registerRequest));
    }


    /**
     * 用户登录
     */
    @PostMapping("/login")
    public R<Map<String, Object>> login(String username, String password) {
        Map<String, Object> map = userInfoService.login(username, password);
        return R.ok(map);
    }


    /**
     * 测试1 需要登陆 头信息要包含 token
     */
    @GetMapping("/test1")
    @RequireLogin
    public R<LoginUserVo> test1() {
        System.out.println("test1");
        return R.ok();
    }

    /**
     * 测试2 不需要登陆
     */
    @GetMapping("/test2")
    public R<LoginUserVo> test2() {
        System.out.println("test2");
        return R.ok();
    }

    /**
     * 根据用户id查询用户信息
     */
    @PostMapping("/getById")
    public R<UserInfoDTO> getById(@RequestParam Long id) {
        UserInfo userInfo = userInfoService.getById(id);
        UserInfoDTO userInfoDTO = new UserInfoDTO();

        BeanUtils.copyProperties(userInfo, userInfoDTO);

        return R.ok(userInfoDTO);
    }

    /**
     * 根据用户id查询用户信息
     */
    @PostMapping("/batchGetByIds")
    public R<List<UserInfoDTO>> batchGetByIds(@RequestParam List<Long> ids) {

        List<UserInfo> userInfos = userInfoService.listByIds(ids);

        List<UserInfoDTO> userInfoDTOS = new ArrayList<>();

        for (UserInfo userInfo : userInfos) {
            UserInfoDTO userInfoDTO = new UserInfoDTO();
            BeanUtils.copyProperties(userInfo, userInfoDTO);
            userInfoDTOS.add(userInfoDTO);
        }

        return R.ok(userInfoDTOS);

    }

    /**
     * 用户端-攻略详情-用户添加收藏
     */
    @PostMapping("/favor/strategies")
    public R<Boolean> favorStrategies(Long sid) {
        Boolean reslut = userFavorStrategiesService.favorStrategies(sid);

        //3 redis 存 攻略id 用来 给数据同步使用
        StrategyRedisKeyPrefix.setNewData(sid, redisCache);
        return R.ok(reslut);
    }


    /**
     * feign-系统服务-搜索初始化-分页查询所有的用户信息
     */
    @PostMapping("/getAllUser")
    public R<List<UserInfo>> getAllUser(@RequestParam("current") Integer current, @RequestParam("size") Integer size) {
        QueryWrapper<UserInfo> queryWrapper = new QueryWrapper<>();
        int a = (current - 1) * size;
        queryWrapper.last("limit " + a + "," + size);
        List<UserInfo> list = userInfoService.list(queryWrapper);
        return R.ok(list);
    }

    /**
     * feign-根据词条查询用户信息
     *
     * @param keyword
     * @return
     */
    @PostMapping("/findUserByDestName")
    R<List<UserInfoDTO>> findUserByDestName(@RequestParam String keyword) {

        QueryWrapper<UserInfo> queryWrapper = new QueryWrapper<>();
        queryWrapper.like("city", keyword);
        queryWrapper.like("info", keyword);

        List<UserInfo> userInfos = userInfoService.list(queryWrapper);

        ArrayList<UserInfoDTO> userInfoDTOS = new ArrayList<>();

        for (UserInfo userInfo : userInfos) {
            UserInfoDTO userInfoDTO = new UserInfoDTO();
            BeanUtils.copyProperties(userInfo, userInfoDTO);
            userInfoDTOS.add(userInfoDTO);
        }

        return R.ok(userInfoDTOS);
    }

    /**
     * feign 根据id 获取用户信息
     */
    @PostMapping("/getUserById")
    public R<UserInfoDTO> getUserById(@RequestParam Long id) {
        UserInfo userInfo = userInfoService.getById(id);

        //封装数据
        UserInfoDTO userInfoDTO = new UserInfoDTO();
        BeanUtils.copyProperties(userInfo, userInfoDTO);

        return R.ok(userInfoDTO);
    }

}
