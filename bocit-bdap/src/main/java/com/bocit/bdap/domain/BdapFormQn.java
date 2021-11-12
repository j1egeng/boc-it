package com.bocit.bdap.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 bdap_form_qn
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Data
public class BdapFormQn extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Long id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private Long formId;
	/** $column.columnComment */
	private Long formSecId;
	/** $column.columnComment */
	private String title;
	/** $column.columnComment */
	private String type;
	/** $column.columnComment */
	private Integer sequence;
	/** dict_type_id  */
	private String options;
	/** $column.columnComment */
	private String textContent;
	/** $column.columnComment */
	private Integer length;
	/** $column.columnComment */
	private String isRequired;
	/** $column.columnComment */
	private String status;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	private String isAmendable;

	/*public void setId(Long id)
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
	public void setFormSecId(Long formSecId) 
	{
		this.formSecId = formSecId;
	}

	public Long getFormSecId() 
	{
		return formSecId;
	}
	public void setTitle(String title) 
	{
		this.title = title;
	}

	public String getTitle() 
	{
		return title;
	}
	public void setType(String type) 
	{
		this.type = type;
	}

	public String getType() 
	{
		return type;
	}
	public void setSequence(Integer sequence) 
	{
		this.sequence = sequence;
	}

	public Integer getSequence() 
	{
		return sequence;
	}
	public void setOptions(String options) 
	{
		this.options = options;
	}

	public String getOptions() 
	{
		return options;
	}
	public String getTextContent() {
		return textContent;
	}

	public void setTextContent(String content) {
		this.textContent = content;
	}
	public void setIsRequired(String isRequired) 
	{
		this.isRequired = isRequired;
	}

	public String getIsRequired() 
	{
		return isRequired;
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
	}*/

    @Override
	public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("id", getId())
            .append("version", getVersion())
            .append("formId", getFormId())
            .append("formSecId", getFormSecId())
            .append("title", getTitle())
            .append("type", getType())
            .append("sequence", getSequence())
            .append("options", getOptions())
            .append("isRequired", getIsRequired())
            .append("status", getStatus())
            .append("createdBy", getCreatedBy())
            .append("createdTime", getCreatedTime())
            .append("updatedBy", getUpdatedBy())
            .append("updatedTime", getUpdatedTime())
            .append("isAmendable", getIsAmendable())
            .toString();
    }

/*
	public Integer getLength() {
		return length;
	}

	public void setLength(Integer length) {
		this.length = length;
	}
*/


}