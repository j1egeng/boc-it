package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum PriorityStatus
{
    NORMAL("0"), URGENT("1");

    private final String info;

    PriorityStatus(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
