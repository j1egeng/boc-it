package com.bocit.opwt.entity.vo;

import com.bocit.common.annotation.Excel;
import lombok.Data;

import java.sql.Time;
import java.util.Date;

@Data
public class OpwtAppTaskVoExcel
{
	@Excel(name = "序号")
	private int index;

	@Excel(name = "时间")
	private String taskTime;

	@Excel(name = "运维组日常监控及工作安排")
	private String taskDetails;

	@Excel(name="Done By")
	private String done;

	@Excel(name = "Checked By")
	private String checkedBy;

	@Excel(name="Remark")
	private String remark;
}
