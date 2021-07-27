package com.bocit.bdap.entity.vo;

import java.util.Date;
import java.util.List;
import java.util.Map;

import com.bocit.bdap.domain.BdapFormQn;
import com.bocit.bdap.domain.BdapFormSec;
import com.bocit.common.core.domain.BaseEntity;
import com.bocit.system.domain.SysDictData;
import com.bocit.system.domain.SysDictType;

import lombok.Data;

@Data
public class BdapFormRendererVo
{
	/** id */
	private Long id;
	/** 版本 */
	private Float version;
	/** 名称 */
	private String name;
	/** 描述 */
	private String description;
	/** 权限 */
	private String perms;
	/** 顺序 */
	private int sequence;
	/** 状态 */
	private String status;
	/** 表段 */
	private List<BdapFormSec> bdapformSec;
	/** 字段 */
	private List<BdapFormQn> bdapformQn;
	/** 字典List */
	private Map<Long, List<SysDictData>> formQnDictList;
	
}
