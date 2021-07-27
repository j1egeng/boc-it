package com.bocit.bdap.entity.vo;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;

import java.util.Date;

@Data
public class BdapCommentVo 
{
	/** ID */
	private Integer id;
	/** app id */
	private Integer appId;

	private String refNo;

	private String actionType;

	private String actionEvent;

	private String remarks;

	private String createdBy;

	private Date createdTime;

	private String assignee;

	private String assignGroup;
}