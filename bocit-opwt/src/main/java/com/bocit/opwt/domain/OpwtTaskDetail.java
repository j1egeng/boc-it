package com.bocit.opwt.domain;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import org.springframework.format.annotation.DateTimeFormat;

import java.util.Date;

/**
 * 表 opwt_task_detail
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Data
public class OpwtTaskDetail extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Integer id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private Integer taskTypeId;
	/** $column.columnComment */
	private String status;
	/** $column.columnComment */
	private String inputField1;
	/** $column.columnComment */
	private String inputField2;
	/** $column.columnComment */
	private String inputField3;
	/** $column.columnComment */
	private String inputValDefault1;
	/** $column.columnComment */
	private String inputValDefault2;
	/** $column.columnComment */
	private String inputValDefault3;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	private String startTime;

	private String detail;

	private String endTime;

}