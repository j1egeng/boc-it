package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum AppointRole
{
    APPLICANT("srac_applicant"), OPERATOR("srac_operator"), APPROVER("srac_approver"), ADMIN("srac_admin");

    private final String info;

    AppointRole(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
