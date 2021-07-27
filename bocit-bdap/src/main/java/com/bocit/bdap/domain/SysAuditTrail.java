package com.bocit.bdap.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 sys_audit_trail
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public class SysAuditTrail extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Integer id;
	/** $column.columnComment */
	private Float version;
	/** $column.columnComment */
	private String tableName;
	/** $column.columnComment */
	private String columnName;
	/** $column.columnComment */
	private String actionType;
	/** $column.columnComment */
	private String oldValue;
	/** $column.columnComment */
	private String newValue;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	public void setId(Integer id)
	{
		this.id = id;
	}

	public Integer getId()
	{
		return id;
	}
	public void setVersion(Float version) 
	{
		this.version = version;
	}

	public Float getVersion() 
	{
		return version;
	}
	public void setTableName(String tableName) 
	{
		this.tableName = tableName;
	}

	public String getTableName() 
	{
		return tableName;
	}
	public void setColumnName(String columnName) 
	{
		this.columnName = columnName;
	}

	public String getColumnName() 
	{
		return columnName;
	}
	public void setActionType(String actionType) 
	{
		this.actionType = actionType;
	}

	public String getActionType() 
	{
		return actionType;
	}
	public void setOldValue(String oldValue) 
	{
		this.oldValue = oldValue;
	}

	public String getOldValue() 
	{
		return oldValue;
	}
	public void setNewValue(String newValue) 
	{
		this.newValue = newValue;
	}

	public String getNewValue() 
	{
		return newValue;
	}
	public void setUpdatedBy(Long updatedBy) 
	{
		this.updatedBy = updatedBy;
	}

	public Long getUpdatedBy() 
	{
		return updatedBy;
	}
	public void setUpdatedTime(Date updatedTime) 
	{
		this.updatedTime = updatedTime;
	}

	public Date getUpdatedTime() 
	{
		return updatedTime;
	}

    @Override
	public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("id", getId())
            .append("version", getVersion())
            .append("tableName", getTableName())
            .append("columnName", getColumnName())
            .append("actionType", getActionType())
            .append("oldValue", getOldValue())
            .append("newValue", getNewValue())
            .append("updatedBy", getUpdatedBy())
            .append("updatedTime", getUpdatedTime())
            .toString();
    }
}