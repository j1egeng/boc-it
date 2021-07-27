package com.bocit.common.enums;

/**
 * 用户状态
 * 
 * @author Yumin
 */
public enum VisitorStatus
{
	PENDING_VISIT("0"), CHECK_IN("1"), CHECK_OUT("2"), 
	PENDING_APPROVAL("3"), REJECTED("4"), CANCELLED("5");

    private final String info;

    VisitorStatus(String info)
    {
        this.info = info;
    }

    public String getInfo()
    {
        return info;
    }
}
