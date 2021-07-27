package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum VisitorType
{
    STAFF("0"), GUEST("1");

    private final String info;

    VisitorType(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
