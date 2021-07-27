package com.bocit.bdap.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 bdap_form_sec
 * 
 * @author Yumin
 * @date 2021-04-23
 */
public class BdapFormSec extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Long id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private Long formId;
	/** $column.columnComment */
	private String title;
	/** $column.columnComment */
	private Integer sequence;
	/** $column.columnComment */
	private String perms;
	/** $column.columnComment */
	private String status;
	/** $column.columnComment */
	private String javascript;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	public void setId(Long id) 
	{
		this.id = id;
	}

	public Long getId() 
	{
		return id;
	}
	public void setVersion(Integer version) 
	{
		this.version = version;
	}

	public Integer getVersion() 
	{
		return version;
	}
	public void setFormId(Long formId) 
	{
		this.formId = formId;
	}

	public Long getFormId() 
	{
		return formId;
	}
	public void setTitle(String title) 
	{
		this.title = title;
	}

	public String getTitle() 
	{
		return title;
	}
	public void setSequence(Integer sequence) 
	{
		this.sequence = sequence;
	}

	public Integer getSequence() 
	{
		return sequence;
	}
	public void setPerms(String perms) 
	{
		this.perms = perms;
	}

	public String getPerms() 
	{
		return perms;
	}
	public void setStatus(String status) 
	{
		this.status = status;
	}

	public String getStatus() 
	{
		return status;
	}
	public void setCreatedBy(Long createdBy) 
	{
		this.createdBy = createdBy;
	}

	public Long getCreatedBy() 
	{
		return createdBy;
	}
	public void setCreatedTime(Date createdTime) 
	{
		this.createdTime = createdTime;
	}

	public Date getCreatedTime() 
	{
		return createdTime;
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
            .append("formId", getFormId())
            .append("title", getTitle())
            .append("sequence", getSequence())
            .append("perms", getPerms())
            .append("status", getStatus())
            .append("createdBy", getCreatedBy())
            .append("createdTime", getCreatedTime())
            .append("updatedBy", getUpdatedBy())
            .append("updatedTime", getUpdatedTime())
            .toString();
    }
}