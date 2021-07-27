package com.bocit.bdap.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;

import java.util.Date;

/**
 * 表 bdap_comment
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Data
public class BdapComment extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Integer id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private Integer appId;
	/** $column.columnComment */
	private String actionType;
	/** $column.columnComment */
	private String actionEvent;
	/** $column.columnComment */
	private String remarks;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	private String assignee;

	private String assignGroup;
}