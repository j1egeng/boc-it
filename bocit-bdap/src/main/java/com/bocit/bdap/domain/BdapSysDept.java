package com.bocit.bdap.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;

/**
 * 表 sys_dept
 * 
 * @author Yumin
 * @date 2021-05-12
 */
@Data
public class BdapSysDept extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Long deptId;
	/** $column.columnComment */
	private Long parentId;
	/** $column.columnComment */
	private String ancestors;
	/** $column.columnComment */
	private String deptName;
	/** $column.columnComment */
	private String deptNameCn;
	/** $column.columnComment */
	private String deptShortName;
	/** $column.columnComment */
	private Integer orderNum;
	/** $column.columnComment */
	private String leader;
	/** $column.columnComment */
	private String phone;
	/** $column.columnComment */
	private String email;
	/** $column.columnComment */
	private String status;
	/** $column.columnComment */
	private String delFlag;


}