package com.bocit.serverroom.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;

import com.bocit.common.constant.AppointConstants;
import com.bocit.common.core.domain.BaseEntity;
import com.bocit.common.utils.DateUtils;

import java.util.Date;

/**
 * 表 srac_oper_log
 * 
 * @author Yumin
 * @date 2019-05-14
 */
public class OperLog extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	private Integer id;

	private Integer visitorId;
	
	private Integer appointmentId;

	private String operation;

	private String operateBy;

	private Date operateDate;

	private String comment;

	public OperLog(Visitor visitor) {
		this.visitorId = visitor.getId();
		this.operation = (String) visitor.getParams().get(AppointConstants.OPERATION);
		this.operateBy = (String) visitor.getParams().get(AppointConstants.OPERATED_BY);
		this.operateDate = DateUtils.getNowDate();
		this.appointmentId = visitor.getAppointmentId();
	}
	
	public OperLog() {}

	public void setId(Integer id) 
	{
		this.id = id;
	}

	public Integer getId() 
	{
		return id;
	}
	public void setVisitorId(Integer visitorId) 
	{
		this.visitorId = visitorId;
	}

	public Integer getVisitorId() 
	{
		return visitorId;
	}
	public void setOperation(String operation) 
	{
		this.operation = operation;
	}

	public String getOperation() 
	{
		return operation;
	}
	public void setOperateBy(String operateBy) 
	{
		this.operateBy = operateBy;
	}

	public String getOperateBy() 
	{
		return operateBy;
	}
	public void setOperateDate(Date operateDate) 
	{
		this.operateDate = operateDate;
	}

	public Date getOperateDate() 
	{
		return operateDate;
	}
	public void setComment(String comment) 
	{
		this.comment = comment;
	}

	public String getComment() 
	{
		return comment;
	}
	
    public Integer getAppointmentId() {
		return appointmentId;
	}

	public void setAppointmentId(Integer appointmentId) {
		this.appointmentId = appointmentId;
	}

	public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("id", getId())
            .append("visitorId", getVisitorId())
            .append("appointmentId", getAppointmentId())
            .append("operation", getOperation())
            .append("operateBy", getOperateBy())
            .append("operateDate", getOperateDate())
            .append("comment", getComment())
            .append("createBy", getCreateBy())
            .append("createTime", getCreateTime())
            .append("updateBy", getUpdateBy())
            .append("updateTime", getUpdateTime())
            .toString();
    }
}