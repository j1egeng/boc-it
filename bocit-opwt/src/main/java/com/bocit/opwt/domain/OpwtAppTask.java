package com.bocit.opwt.domain;

import lombok.Data;
import org.apache.commons.lang3.builder.ToStringBuilder;
import org.apache.commons.lang3.builder.ToStringStyle;
import com.bocit.common.core.domain.BaseEntity;
import java.util.Date;

/**
 * 表 opwt_app_task
 * 
 * @author Yumin
 * @date 2021-07-15
 */
@Data
public class OpwtAppTask extends BaseEntity
{
	private static final long serialVersionUID = 1L;
	

	private Integer id;

	private Integer version;

	private Integer taskDetailId;

	private Integer appId;

	private String doneBy;

	private String checkedBy;
	
	private String remark;

	private String inputValue1;

	private String inputValue2;

	private String inputValue3;

	private String createdBy;

	private Date createdTime;

	private String updatedBy;

	private Date updatedTime;
	
	private Date DoneTime;



}