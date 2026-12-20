package com.bocit.bdap.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 bdap_app
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Data
public class BdapApp extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** id */
	private Integer id;
	/** 版本 */
	private Integer version;
	/** 业务id */
	private Integer bizId;
	/** 工作流id */
	private String workflowId;
	/** 执行id */
	private String executionId;
	/** 编号 */
	private String refNo;
	/** 分配人id */
	private Long assigneeId;
	/** 申请状态 */
	private String status;
	/** 提交日期 */
	private Date submittedTime;
	/** 提交部门id */
	private Long submittedDep;
	/** 结束日期 */
	private Date finishedTime;
	/** 结束部门 */
	private String finishedDep;
	/** 创建人 */
	private Long appCreatedBy;
	/** 创建时间 */
	private Date appCreatedTime;
	/** 更新人 */
	private Long appUpdatedBy;
	/** 更新时间 */
	private Date appUpdatedTime;

	private String assignee;

	private String assignGroup;

	private String owner;

	private String contactedWith;

	private String task;
	private String taskId;
	private Long ownerId;
}