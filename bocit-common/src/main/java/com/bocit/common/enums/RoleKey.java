package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum RoleKey
{
	APPOINT_APPLICANT("srac_applicant"), 
	APPOINT_OPERATOR("srac_operator"),
	APPOINT_APPROVER("srac_approver"),
	APPOINT_ADMIN("srac_admin");

    private final String info;

    RoleKey(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
