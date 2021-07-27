package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author ruoyi
 */
public enum UserType
{
    SYSTEM_ACCOUNT("00", "System Account"), LDAP_ACCOUNT("01", "LDAP Account");

    private final String code;
    private final String info;

    UserType(String code, String info)
    {
        this.code = code;
        this.info = info;
    }

    public String getCode()
    {
        return code;
    }

    public String getInfo()
    {
        return info;
    }
}
