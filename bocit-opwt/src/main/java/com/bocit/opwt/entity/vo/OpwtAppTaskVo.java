package com.bocit.opwt.entity.vo;

import java.sql.Time;
import java.util.Date;

import com.bocit.common.core.domain.BaseEntity;
import com.bocit.opwt.domain.OpwtAppTask;

import lombok.Data;

@Data
public class OpwtAppTaskVo
{
	private Integer id;

	private Integer taskDetailId;

	private Integer appId;

	private String doneBy;

	private String checkedBy;
	
	private Time startTime;
	
	private Time endTime;

	private String detail;
	
	private String remark;

	/**task detail inputField1*/
	private String inputField1;
	
	/**task detail inputField2*/
	private String inputField2;

	/**task detail inputField3*/
	private String inputField3;
	
	/**task inputValue1*/
	private String inputValue1;

	/**task inputValue2*/
	private String inputValue2;

	/**task inputValue3*/
	private String inputValue3;

	private String inputValDefault1;

	private String inputValDefault2;

	private String inputValDefault3;
	
	private String createdBy;

	private Date createdTime;

	private String updatedBy;

	private Date updatedTime;
	
	private Date DoneTime;

}
