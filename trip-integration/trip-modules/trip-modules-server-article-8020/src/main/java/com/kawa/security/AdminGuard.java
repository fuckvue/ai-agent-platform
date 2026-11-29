package com.kawa.security;

import com.kawa.components.AuthenticationUtils;
import com.kawa.entity.UserInfo;
import com.kawa.exception.BusinessException;
import com.kawa.utils.R;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 运营端写操作的权限闸门。
 *
 * <p>约定（与前端菜单一致）：
 * <ul>
 *   <li>level ≥ 1000：管理员，全权限</li>
 *   <li>level ≥ 11：运营，可审核/评论/增删内容</li>
 *   <li>其它：普通用户，只读</li>
 * </ul>
 * 前端隐藏菜单只是体验，这里才是真正的拦截点。
 */
@Component
public class AdminGuard {

    @Autowired
    private AuthenticationUtils authenticationUtils;

    /** 当前登录用户；未登录抛 505 */
    public UserInfo current() {
        UserInfo user = authenticationUtils.getUser();
        if (user == null) {
            throw new BusinessException(505, "用户未认证");
        }
        return user;
    }

    /** 要求运营及以上（level ≥ 11） */
    public UserInfo requireOperator() {
        UserInfo user = current();
        int level = user.getLevel() == null ? 0 : user.getLevel();
        if (level < 11) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "权限不足：需要运营及以上");
        }
        return user;
    }

    /** 要求管理员（level ≥ 1000） */
    public UserInfo requireAdmin() {
        UserInfo user = current();
        int level = user.getLevel() == null ? 0 : user.getLevel();
        if (level < 1000) {
            throw new BusinessException(R.CODE_ERROR_PARAM, "权限不足：需要管理员");
        }
        return user;
    }
}
