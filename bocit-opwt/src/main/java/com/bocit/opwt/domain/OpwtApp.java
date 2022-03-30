package com.bocit.opwt.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;
import lombok.Data;
/**
 * 表 opwt_app
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Data
public class OpwtApp extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Integer id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private String status;
	/** $column.columnComment */
	private String refNo;
	/** $column.columnComment */
	private Date taskDate;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Long updatedBy;
	/** $column.columnComment */
	private Date updatedTime;

	private Integer taskTypeId;

	private String assign;

	private boolean checkerReq;
	
}