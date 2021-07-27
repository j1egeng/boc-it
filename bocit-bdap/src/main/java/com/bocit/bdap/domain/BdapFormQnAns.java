package com.bocit.bdap.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;

import lombok.Data;

import java.util.Date;

/**
 * 表 bdap_form_qn_ans
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Data
public class BdapFormQnAns extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Long id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private Long formId;
	/** $column.columnComment */
	private Long formQnId;
	/** $column.columnComment */
	private Integer appId;
	/** $column.columnComment */
	private String ansValue;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;


    @Override
	public String toString() {
        return new ToStringBuilder(this,ToStringStyle.MULTI_LINE_STYLE)
            .append("id", getId())
            .append("version", getVersion())
            .append("formId", getFormId())
            .append("formQnId", getFormQnId())
            .append("appId", getAppId())
            .append("ansValue", getAnsValue())
            .append("createdBy", getCreatedBy())
            .append("createdTime", getCreatedTime())
            .append("updatedBy", getUpdatedBy())
            .append("updatedTime", getUpdatedTime())
            .toString();
    }
}