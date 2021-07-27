package com.bocit.bdap.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 bdap_workflow
 * 
 * @author Yumin
 * @date 2021-06-03
 */
@Data
public class BdapWorkflow extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Integer id;
	/** $column.columnComment */
	private Integer version;
	/** $column.columnComment */
	private String workflowName;
	/** $column.columnComment */
	private String deployId;
	/** $column.columnComment */
	private Long createdBy;
	/** $column.columnComment */
	private Date createdTime;
	/** $column.columnComment */
	private Date upadteTime;
	/** $column.columnComment */
	private String category;
	/** $column.columnComment */
	private String status;

	private String diagramName;


}