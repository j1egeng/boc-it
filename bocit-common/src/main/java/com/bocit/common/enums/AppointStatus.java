package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum AppointStatus
{
    APPLIED("0"), REJECTED("1"), APPROVED("2"), CANCELLED("3");

    private final String info;

    AppointStatus(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
