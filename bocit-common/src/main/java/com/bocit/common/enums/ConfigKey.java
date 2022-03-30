package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum ConfigKey
{
	CORE_BOC_URL("sys.core.boc.url"),
	CORE_AUTH_URI("sys.core.auth.uri"),
	CORE_USER_INFO_URI("sys.core.user.info.uri"),
	CORE_USER_INFO_DEPT_URI("sys.core.user.info.dept.uri"),
	USER_OPWT_TEMP_ROLE("user.opwt.temp.role");

    private final String info;

    ConfigKey(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
