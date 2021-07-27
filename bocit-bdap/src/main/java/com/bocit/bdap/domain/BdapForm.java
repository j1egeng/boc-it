package com.bocit.bdap.domain;

import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;
import lombok.Data;
/**
 * 表 bdap_form
 * 
 * @author Yumin
 * @date 2021-04-23
 */
@Data
public class BdapForm extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	
	/** id */
	private Long id;
	/** 父节点id */
	private Long parentId;
	/** 行序号 */
	private Long rownum;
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
	/** javascript定制*/
	private String javascript;
	/** 创建人*/
	private Long createdBy;
	/** 创建日期 */
	private Date createdTime;
	/** 更新人 */
	private Long updatedBy;
	/** 更新日期 */
	private Date updatedTime;
	/** 创建人用户名*/
	private String createdByUsername;

}