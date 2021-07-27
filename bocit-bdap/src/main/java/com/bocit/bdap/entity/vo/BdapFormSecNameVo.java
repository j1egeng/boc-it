package com.bocit.bdap.entity.vo;

import java.util.Date;

import com.bocit.common.core.domain.BaseEntity;

import lombok.Data;

@Data
public class BdapFormSecNameVo extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** $column.columnComment */
	private Long id;
	/** $column.columnComment */
	private String title;

}
