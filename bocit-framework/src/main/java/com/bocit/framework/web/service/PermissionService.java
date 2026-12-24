package com.bocit.framework.web.service;

import com.bocit.framework.util.ShiroUtils;
import com.bocit.system.domain.SysUser;
import org.apache.shiro.SecurityUtils;
import org.springframework.stereotype.Service;

/**
 * RuoYi首创 js调用 thymeleaf 实现按钮权限可见性
 * 
 * @author ruoyi
 */
@Service("permission")
public class PermissionService
{
    public String hasPermi(String permission)
    {
        return isPermittedOperator(permission) ? "" : "hidden";
    }

    public String hasRole(String role)
    {
        return hasRoleOperator(role) ? "" : "hidden";
    }

    /**
     * 当前登录用户的数字 ID，用于前端按用户隔离待核对操作号存储（不暴露敏感信息）。
     */
    public Long currentUserId()
    {
        try
        {
            SysUser user = ShiroUtils.getSysUser();
            return user == null ? null : user.getUserId();
        }
        catch (Exception e)
        {
            return null;
        }
    }

    /**
     * 判断用户是否拥有某个权限
     * 
     * @param permission 权限字符串
     * @return 结果
     */
    private boolean isPermittedOperator(String permission)
    {
        return SecurityUtils.getSubject().isPermitted(permission);
    }

    /**
     * 判断用户是否拥有某个角色
     * 
     * @param role 角色字符串
     * @return 结果
     */
    public boolean hasRoleOperator(String role)
    {
        return SecurityUtils.getSubject().hasRole(role);
    }

}
